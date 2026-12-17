package dev.govnoshevanie2;

import com.google.gson.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.enchantment.LevelBasedValue;
import java.util.*;

/** Native registry/effect checks, independent of the pure distribution test. */
final class NexusArtifactChecks {
    static void run(MinecraftServer server,List<String> checks){
        relicStacking(server,checks);
        catalogueCoverage(server,checks);
        var profile=NexusProfile.create(9131,0x4e585155414c4954L,9131,0);
        var compiled=NexusCompiler.compile(server,profile,null);
        var registry=compiled.access().lookupOrThrow(Registries.ENCHANTMENT);
        int generated=0,providers=0;boolean ownName=false;var components=new HashSet<String>();
        for(var e:compiled.definitions()){
            var d=e.getAsJsonObject();String type=d.get("registry").getAsString();
            if(type.equals("minecraft:enchantment")){
                generated++;require(d.get("artifact_generator").getAsInt()==3,"definition is not the corrected native catalogue");
                var value=d.getAsJsonObject("value");components.addAll(value.getAsJsonObject("effects").keySet());
                ownName|=value.getAsJsonObject("description").get("translate").getAsString().equals("enchantment.govnoshevanie2.nexus_generated.name");
                Enchantment.DIRECT_CODEC.parse(compiled.access().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE),value).getOrThrow();
            }
            if(type.equals("minecraft:enchantment_provider"))providers++;
        }
        require(generated>=5&&providers==3&&ownName,"missing true generated definitions/providers");
        checks.add("fresh native enchantments have independent names/effect compositions and all three provider codecs: "+generated+" enchants, "+components.size()+" component families");

        var first=compiled.definitions().asList().stream().map(JsonElement::getAsJsonObject)
                .filter(d->d.get("registry").getAsString().equals("minecraft:enchantment")).findFirst().orElseThrow();
        var holder=registry.getOrThrow(ResourceKey.create(Registries.ENCHANTMENT,Identifier.parse(first.get("id").getAsString())));
        var suitable=holder.value().getSupportedItems().stream().filter(h->!h.value().getDefaultInstance().isEmpty()).findFirst().orElseThrow().value();
        var item=suitable.getDefaultInstance();var values=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);values.set(holder,1);item.set(DataComponents.ENCHANTMENTS,values.toImmutable());
        double low=-1,high=-1;int withinMaximum=0;
        for(double unit:new double[]{.1,.5,.9,.99,.9999}){
            var drop=NexusArtifacts.rollLoot(item.copy(),server,1,unit,0);
            int rolledLevel=drop.get(DataComponents.ENCHANTMENTS).getLevel(holder);
            require(rolledLevel>=1,"loot produced a nonpositive enchantment level");
            if(rolledLevel<=holder.value().getMaxLevel())withinMaximum++;
            double q=NexusArtifacts.storedQuality(drop);
            require(Double.isFinite(q)&&q>=0&&drop.getCount()==1&&drop.getMaxStackSize()==64,"invalid rolled artifact");
            if(low<0)low=q;high=q;
            var before=drop.get(DataComponents.ENCHANTMENTS);NexusArtifacts.refreshLegacy(drop,server);
            require(Math.abs(q-NexusArtifacts.storedQuality(drop))<1e-8&&before.equals(drop.get(DataComponents.ENCHANTMENTS)),"refresh changed quality/effects");
        }
        require(withinMaximum>=4,"ordinary loot ignored the enchantment maximum");
        require(high>low+1,"actual loot strengths do not respond to quality tail");
        var shallow=NexusArtifacts.rollLoot(item.copy(),server,1,.5,0);
        var deep=NexusArtifacts.rollLoot(item.copy(),server,20,.5,0);
        require(NexusArtifacts.storedQuality(deep)>NexusArtifacts.storedQuality(shallow),"depth does not improve actual artifact strength");
        checks.add("ordinary loot respects each enchantment maximum; component/ability quality retains depth/tail growth; refresh preserves actual levels");

        var log=Items.OAK_LOG.getDefaultInstance();var useless=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        useless.set(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PIERCING),5);
        log.set(DataComponents.ENCHANTMENTS,useless.toImmutable());NexusArtifacts.applyArtifact(log,new NexusArtifacts.Stats(1,0,0,5,10000));
        NexusArtifacts.refreshLegacy(log,server);
        require(NexusArtifacts.storedQuality(log)==0,"Piercing V log receives quality for an unusable bonus");
        var badGenerated=Items.OAK_LOG.getDefaultInstance();badGenerated.set(DataComponents.ENCHANTMENTS,values.toImmutable());
        NexusArtifacts.refreshLegacy(badGenerated,server);require(NexusArtifacts.storedQuality(badGenerated)==0,"unsupported generated enchantment inflated log quality");
        require(NexusArtifacts.quality(new NexusArtifacts.Stats(1,0,0,0,1e100))>100,"quality still capped at100");
        require(new LevelBasedValue.LevelsSquared(0).calculate(100_000)>9.9e9,"native levels-squared overflow persists");
        checks.add("unusable log enchantments score zero, quality exceeds100 without a denominator, and native squared values survive level100000");

        var oldGear=Items.DIAMOND_SWORD.getDefaultInstance();
        var vanillaSharpness=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS);
        var oldGearValues=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        int legacyLevel=MobGearEnchantments.legacyLevel(1_000_000,holder.value().getMaxLevel(),5000);
        oldGearValues.set(holder,legacyLevel);
        oldGearValues.set(vanillaSharpness,MobGearEnchantments.legacyLevel(1_000_000,vanillaSharpness.value().getMaxLevel(),5000));
        oldGear.set(DataComponents.ENCHANTMENTS,oldGearValues.toImmutable());
        require(MobGearEnchantments.rescaleGenerated(oldGear,1_000_000,5000),"ordinary legacy mob gear did not migrate");
        require(oldGear.get(DataComponents.ENCHANTMENTS).getLevel(holder)==legacyLevel,"legacy mob migration changed a found Nexus level");
        require(oldGear.get(DataComponents.ENCHANTMENTS).getLevel(vanillaSharpness)==MobGearEnchantments.level(vanillaSharpness,1_000_000,5000),"vanilla distance rule changed");
        checks.add("mob gear provenance migration preserves generated Nexus levels while retaining vanilla distance scaling");

        // Simulate an actual old catalogue on unused IDs. Existing effects must survive upgrade.
        var legacyProfile=NexusProfile.create(9132,profile.seed(),9132,0);
        String oldPrefix=profile.key("").toString(),newPrefix=legacyProfile.key("").toString();
        var legacy=JsonParser.parseString(compiled.definitions().toString().replace(oldPrefix,newPrefix)).getAsJsonArray();
        var oldValues=new HashMap<String,JsonElement>();
        for(var e:legacy){var d=e.getAsJsonObject();if(d.get("registry").getAsString().equals("minecraft:enchantment")){
            d.addProperty("artifact_generator",2);oldValues.put(d.get("id").getAsString(),d.get("value").deepCopy());
        }}
        var migrated=NexusCompiler.compile(server,legacyProfile,legacy);
        int fresh=0,retained=0;
        for(var e:migrated.definitions()){
            var d=e.getAsJsonObject();String id=d.get("id").getAsString();
            if(oldValues.containsKey(id)){require(d.get("value").equals(oldValues.get(id)),"old item effect changed in migration");retained++;}
            if(d.has("artifact_generator")&&d.get("artifact_generator").getAsInt()==3)fresh++;
            if(d.get("registry").getAsString().equals("minecraft:loot_table")||d.get("registry").getAsString().equals("minecraft:enchantment_provider"))
                require(!containsReference(d.get("value"),oldValues.keySet()),"unopened loot/provider still references legacy catalogue");
        }
        require(retained==oldValues.size()&&fresh>=5,"legacy catalogue upgrade lost old effects or new definitions");
        require(NexusSpecialMobs.rewriteEntityLootDefinitions(legacyProfile,migrated.definitions())>=0,"entity loot migration failed");
        // compile publishes append-only native registries. A real restart restores
        // against absent IDs; simulate that baseline with a fresh world namespace,
        // preserving every serialized value and reference under the same mapping.
        var restartProfile=NexusProfile.create(9133,legacyProfile.seed(),9133,legacyProfile.depth());
        String persistedPrefix=legacyProfile.key("").toString(),restartPrefix=restartProfile.key("").toString();
        var restartSaved=JsonParser.parseString(migrated.definitions().toString().replace(persistedPrefix,restartPrefix)).getAsJsonArray();
        var again=NexusCompiler.compile(server,restartProfile,restartSaved);
        require(sameSavedDefinitions(restartSaved,again.definitions()),"v3 restart restore changed definitions: "+firstDefinitionDifference(restartSaved,again.definitions()));
        checks.add("v2 item IDs/effects retained; v3 catalogue appended once; unopened loot/providers redirected and restart migration idempotent");
    }
    private static void relicStacking(MinecraftServer server,List<String> checks){
        var level=server.overworld();
        var ops=level.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        for(var type:List.of(Items.OAK_LOG,Items.ENCHANTED_BOOK,Items.POTION,Items.DIAMOND_SWORD,Items.DIAMOND_CHESTPLATE,Items.ELYTRA)){
            var stack=type.getDefaultInstance();
            if(stack.has(DataComponents.MAX_DAMAGE))stack.setDamageValue(13);
            NexusArtifacts.applyArtifact(stack,new NexusArtifacts.Stats(0,0,0,0,3));
            stack.setCount(64);var lore=stack.get(DataComponents.LORE);
            int damage=stack.getDamageValue(),maximum=stack.getMaxDamage();
            var quality=NexusArtifacts.storedQuality(stack);
            NexusArtifacts.refreshMarked(stack);NexusArtifacts.refreshLegacy(stack);
            require(stack.getCount()==64&&stack.getMaxStackSize()==64&&stack.isStackable(),"relic refresh preserves full stack: "+type);
            require(NexusArtifacts.storedQuality(stack)==quality&&stack.getDamageValue()==damage&&stack.getMaxDamage()==maximum,"relic refresh preserves quality/durability: "+type);
            require(stack.get(DataComponents.LORE).equals(lore),"repeated relic refresh duplicates lore: "+type);
            require(!stack.has(DataComponents.MAX_DAMAGE)||stack.get(DataComponents.MAX_STACK_SIZE)==1,"damageable server relic keeps valid raw components: "+type);
            var restored=net.minecraft.world.item.ItemStack.CODEC.parse(ops,net.minecraft.world.item.ItemStack.CODEC.encodeStart(ops,stack).getOrThrow()).getOrThrow();
            require(restored.getCount()==64&&net.minecraft.world.item.ItemStack.isSameItemSameComponents(stack,restored),"full relic stack survives native save codec: "+type);
            var template=net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(stack);
            require(template.getMaxStackSize()==64&&template.create().getCount()==64,"native relic template retains effective stack limit: "+type);
            var mutable=net.minecraft.world.item.component.BundleContents.EMPTY.asMutable();var source=stack.copy();
            require(mutable.tryInsert(source)==64&&source.isEmpty(),"ordinary native bundle accepts 64 relics: "+type);
            var contents=mutable.toImmutable();require(contents.weight().getOrThrow().equals(org.apache.commons.lang3.math.Fraction.ONE),"64 relics have native bundle weight one: "+type);
            var extra=stack.copyWithCount(1);require(mutable.tryInsert(extra)==0&&extra.getCount()==1,"ordinary native bundle rejects relic 65: "+type);
            var extracted=mutable.removeOne();require(extracted.getCount()==64&&extracted.getDamageValue()==damage&&mutable.toImmutable().isEmpty(),"native bundle extraction preserves full relic row and wear: "+type);
            var wire=eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(stack,net.fabricmc.fabric.api.networking.v1.context.PacketContext.get(),level.registryAccess());
            require(wire.get(DataComponents.MAX_STACK_SIZE)==64&&!wire.has(DataComponents.MAX_DAMAGE)&&!wire.has(DataComponents.DAMAGE),"vanilla client relic projection has valid stack64 components: "+type);
            var reversed=eu.pb4.polymer.core.api.item.PolymerItemUtils.getRealItemStack(wire,level.registryAccess());
            require(reversed.getCount()==64&&net.minecraft.world.item.ItemStack.isSameItemSameComponents(stack,reversed),"client projection reverses full relic stack and native durability: "+type);
            require(stack.getDamageValue()==damage&&stack.getMaxDamage()==maximum&&stack.get(DataComponents.LORE).equals(lore),"client relic projection never mutates authoritative wear/lore: "+type);
            if(maximum>0){
                long durabilityLines=wire.get(DataComponents.LORE).lines().stream().filter(line->line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr&&tr.getKey().equals("item.govnoshevanie2.relic.durability")).count();
                require(durabilityLines==1,"native durability appears exactly once in projected relic lore: "+type);
            }
            var bag=Items.BUNDLE.getDefaultInstance();bag.set(DataComponents.BUNDLE_CONTENTS,contents);
            require(eu.pb4.polymer.core.api.item.PolymerItemUtils.isServerItem(template,net.fabricmc.fabric.api.networking.v1.context.PacketContext.get()),"nested relic template signals Polymer recursive container transformation: "+type);
            require(eu.pb4.polymer.core.api.item.PolymerItemUtils.isServerItem(bag,net.fabricmc.fabric.api.networking.v1.context.PacketContext.get()),"ordinary relic bundle signals Polymer recursive transformation: "+type);
            // Polymer transforms nested templates lazily in STREAM_CODEC.encode,
            // not when the outer stack's direct projection getter returns.
            var bagWire=relicWireRoundtrip(level,bag);
            var nested=bagWire.get(DataComponents.BUNDLE_CONTENTS).items().getFirst().create();
            require(nested.getCount()==64&&nested.get(DataComponents.MAX_STACK_SIZE)==64&&!nested.has(DataComponents.MAX_DAMAGE)&&!nested.has(DataComponents.DAMAGE),"ordinary bundle wire projects nested relic limit and wear safely: "+type);
            var nestedRestored=eu.pb4.polymer.core.api.item.PolymerItemUtils.getRealItemStack(nested,level.registryAccess());
            require(nestedRestored.getCount()==64&&net.minecraft.world.item.ItemStack.isSameItemSameComponents(stack,nestedRestored),"actual ordinary bundle wire reverses native relic wear/components: "+type);
        }
        var actor=ProbeActors.create(level,new com.mojang.authlib.GameProfile(java.util.UUID.fromString("d6ae1d70-1327-4eef-8fb1-3a5fbadbe064"),"GV2RelicStack"));
        var held=Items.OAK_LOG.getDefaultInstance();NexusArtifacts.applyArtifact(held,new NexusArtifacts.Stats(0,0,0,0,0));held.setCount(64);
        actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,held);
        for(int i=0;i<3;i++)net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.invoker().interact(actor,level,net.minecraft.world.InteractionHand.MAIN_HAND);
        require(held.getCount()==64&&held.getMaxStackSize()==64&&NexusArtifacts.isArtifact(held),"actual repeated right-click callback keeps all 64 relics");
        require(held.get(DataComponents.LORE).lines().stream().filter(line->line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr&&tr.getKey().equals("item.govnoshevanie2.nexus_artifact.quality")).count()==1,"repeated right-click refresh leaves exactly one quality line");
        actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
        relicEquipmentTransfers(level,actor,checks);
        var sword=Items.DIAMOND_SWORD.getDefaultInstance();NexusArtifacts.applyArtifact(sword,new NexusArtifacts.Stats(0,0,0,0,0));sword.setCount(64);
        sword.hurtAndBreak(7,level,null,ignored->{});
        require(sword.getCount()==64&&sword.getDamageValue()==7,"stackable relic weapons still consume native durability");
        var broken=new int[1];sword.hurtAndBreak(sword.getMaxDamage(),level,null,ignored->broken[0]++);
        require(sword.getCount()==63&&sword.getDamageValue()==0&&broken[0]==1,"breaking stacked relic uses one weapon and leaves fresh unused copies");
        require(Items.DIAMOND_SWORD.getDefaultInstance().getMaxStackSize()==1,"ordinary weapons retain native singleton limit");
        checks.add("relic stack64: logs/books/potions/tools/armor/elytra preserve count, quality, damage, native save/templates/bundle weight and reversible client projection; stacked weapons wear and break one at a time");
    }
    private static net.minecraft.world.item.ItemStack relicWireRoundtrip(net.minecraft.server.level.ServerLevel level,net.minecraft.world.item.ItemStack original){
        var connection=new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var provider=(net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider)connection;
        var buffer=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),level.registryAccess());
        try{
            net.fabricmc.fabric.api.networking.v1.context.PacketContext.runWithContext(provider,()->{
                require(eu.pb4.polymer.common.api.PolymerCommonUtils.isServerNetworkingThread(),"relic wire test enters real Polymer server encoding context");
                net.minecraft.world.item.ItemStack.STREAM_CODEC.encode(buffer,original);
            });
            buffer.readerIndex(0);
            var decoded=new net.minecraft.world.item.ItemStack[1];
            // A vanilla recipient must see the projected components, not server-side unwrapping.
            net.fabricmc.fabric.api.networking.v1.context.PacketContext.runWithoutContext(()->decoded[0]=net.minecraft.world.item.ItemStack.STREAM_CODEC.decode(buffer));
            require(buffer.readableBytes()==0,"native relic bundle wire roundtrip consumes the complete packet value");
            return decoded[0];
        }finally{buffer.release();}
    }
    private static void relicEquipmentTransfers(net.minecraft.server.level.ServerLevel level,net.minecraft.server.level.ServerPlayer actor,List<String> checks){
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        actor.setPos(net.minecraft.world.phys.Vec3.atCenterOf(level.getRespawnData().pos()).add(0,12,0));
        var tridents=level.getEntitiesOfClass(net.minecraft.world.entity.projectile.arrow.ThrownTrident.class,actor.getBoundingBox().inflate(16));
        var beforeIds=tridents.stream().map(net.minecraft.world.entity.Entity::getUUID).collect(java.util.stream.Collectors.toSet());
        var held=Items.TRIDENT.getDefaultInstance();held.setDamageValue(13);NexusArtifacts.applyArtifact(held,new NexusArtifacts.Stats(0,0,0,0,0));held.setCount(64);
        actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,held);
        var thrown=new ArrayList<net.minecraft.world.entity.projectile.arrow.ThrownTrident>();
        try{
            boolean released=((net.minecraft.world.item.TridentItem)Items.TRIDENT).releaseUsing(held,level,actor,held.getUseDuration(actor)-20);
            thrown.addAll(level.getEntitiesOfClass(net.minecraft.world.entity.projectile.arrow.ThrownTrident.class,actor.getBoundingBox().inflate(16)).stream().filter(entity->!beforeIds.contains(entity.getUUID())).toList());
            require(released&&held.getCount()==63&&thrown.size()==1,"native release of 64 relic tridents leaves 63 held and exactly one projectile");
            var projectileStack=thrown.getFirst().getPickupItemStackOrigin();
            require(projectileStack.getCount()==1&&projectileStack.is(Items.TRIDENT)&&NexusArtifacts.isArtifact(projectileStack),"native trident projectile carries one genuine relic");
            require(held.getDamageValue()==13&&projectileStack.getDamageValue()==14,"throw wear applies only to projectile relic and preserves all 63 unused copies");
        }finally{for(var entity:thrown)entity.discard();actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);}
        for(var type:List.of(Items.DIAMOND_HELMET,Items.DIAMOND_CHESTPLATE,Items.DIAMOND_LEGGINGS,Items.DIAMOND_BOOTS,Items.ELYTRA)){
            var armor=type.getDefaultInstance();armor.setDamageValue(13);NexusArtifacts.applyArtifact(armor,new NexusArtifacts.Stats(0,0,0,0,0));armor.setCount(64);
            var equipment=armor.get(DataComponents.EQUIPPABLE);var slot=equipment.slot();
            var saved=actor.getItemBySlot(slot);actor.setItemSlot(slot,net.minecraft.world.item.ItemStack.EMPTY);
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,armor);
            try{
                var result=equipment.swapWithEquipmentSlot(armor,actor);
                var equipped=actor.getItemBySlot(slot);
                require(result.consumesAction()&&armor.getCount()==63&&equipped.getCount()==1&&equipped.is(type),"native armor use equips one relic and leaves 63 held: "+type);
                require(armor.getDamageValue()==13&&equipped.getDamageValue()==13,"native armor equip preserves wear on equipped/unused relics: "+type);
            }finally{actor.setItemSlot(slot,saved);actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);}
        }
        checks.add("native relic transfers: trident64 throws one with wear only on projectile; all four armor slots and elytra equip one and retain 63 unchanged held copies");
    }
    private static boolean sameSavedDefinition(JsonObject expected,JsonObject actual){
        if(expected.equals(actual))return true;
        if(!expected.has("registry")||!actual.has("registry")
                ||!expected.get("registry").getAsString().equals("govnoshevanie2:template")
                ||!actual.get("registry").getAsString().equals("govnoshevanie2:template"))return false;
        // Native compressed NBT can reorder CompoundTag entries while retaining
        // exactly the same structure. Only this payload uses native NBT equality.
        if(!NexusTemplates.decode(expected.get("value").getAsString()).equals(NexusTemplates.decode(actual.get("value").getAsString())))return false;
        var left=expected.deepCopy();var right=actual.deepCopy();
        left.remove("value");right.remove("value");
        return left.equals(right);
    }
    private static boolean sameSavedDefinitions(JsonArray expected,JsonArray actual){
        if(expected.size()!=actual.size())return false;
        for(int i=0;i<expected.size();i++)if(!sameSavedDefinition(expected.get(i).getAsJsonObject(),actual.get(i).getAsJsonObject()))return false;
        return true;
    }
    private static String firstDefinitionDifference(JsonArray expected,JsonArray actual){
        for(int i=0;i<Math.min(expected.size(),actual.size());i++){
            if(sameSavedDefinition(expected.get(i).getAsJsonObject(),actual.get(i).getAsJsonObject()))continue;
            var before=expected.get(i).getAsJsonObject();var after=actual.get(i).getAsJsonObject();
            return "index="+i+" expected="+before.get("registry")+"/"+before.get("id")
                    +" actual="+after.get("registry")+"/"+after.get("id")+" "+firstJsonDifference(before,after,"$");
        }
        return "definition count expected="+expected.size()+" actual="+actual.size();
    }
    private static String firstJsonDifference(JsonElement expected,JsonElement actual,String path){
        if(expected==null||actual==null)return path+" expected="+summary(expected)+" actual="+summary(actual);
        if(expected.isJsonObject()&&actual.isJsonObject()){
            var left=expected.getAsJsonObject();var right=actual.getAsJsonObject();
            for(var entry:left.entrySet())if(!Objects.equals(entry.getValue(),right.get(entry.getKey())))
                return firstJsonDifference(entry.getValue(),right.get(entry.getKey()),path+"."+entry.getKey());
            for(var entry:right.entrySet())if(!left.has(entry.getKey()))return path+"."+entry.getKey()+" unexpected="+summary(entry.getValue());
        }else if(expected.isJsonArray()&&actual.isJsonArray()){
            var left=expected.getAsJsonArray();var right=actual.getAsJsonArray();
            for(int i=0;i<Math.min(left.size(),right.size());i++)if(!left.get(i).equals(right.get(i)))return firstJsonDifference(left.get(i),right.get(i),path+"["+i+"]");
            if(left.size()!=right.size())return path+" length expected="+left.size()+" actual="+right.size();
        }
        return path+" expected="+summary(expected)+" actual="+summary(actual);
    }
    private static String summary(JsonElement value){
        if(value==null)return "<missing>";
        if(value.isJsonObject())return "object keys="+value.getAsJsonObject().keySet().stream().limit(8).toList();
        if(value.isJsonArray())return "array length="+value.getAsJsonArray().size();
        String text=value.toString();return text.length()>160?text.substring(0,160)+"...":text;
    }
    private static boolean containsReference(JsonElement value,Set<String> ids){
        if(value.isJsonObject())for(var entry:value.getAsJsonObject().entrySet()){
            if(ids.contains(entry.getKey())||containsReference(entry.getValue(),ids))return true;
        }else if(value.isJsonArray()){
            for(var entry:value.getAsJsonArray())if(containsReference(entry,ids))return true;
        }else if(value.isJsonPrimitive()&&value.getAsJsonPrimitive().isString())return ids.contains(value.getAsString());
        return false;
    }
    private static void catalogueCoverage(MinecraftServer server,List<String> checks){
        var components=new HashSet<String>();var types=new HashSet<String>();int definitions=0;
        for(int i=0;i<96;i++){
            // These batches are deliberately not published: no world, chunks or retained registry growth.
            var profile=NexusProfile.create(9200+i,0x47454e454e43484cL+i*977L,9200+i,0);
            var compiler=new NexusCompiler(server,profile);var ids=new ArrayList<String>();
            NexusEnchantmentGenerator.generate(compiler,profile,ids);compiler.sealEnchantments();
            NexusEnchantmentGenerator.providers(compiler,profile,ids);
            for(var e:compiler.definitionView()){
                var d=e.getAsJsonObject();if(!d.get("registry").getAsString().equals("minecraft:enchantment"))continue;
                require(d.get("artifact_generator").getAsInt()==3,"fresh generator revision");
                var value=d.getAsJsonObject("value");require(value.get("max_level").getAsInt()>=2,"maximum must permit visible level progression");
                double first=NexusArtifacts.forEnchantment(compiler.definitionView(),d.get("id").getAsString(),1).usefulness();
                double last=NexusArtifacts.forEnchantment(compiler.definitionView(),d.get("id").getAsString(),value.get("max_level").getAsInt()).usefulness();
                require(last>first&&first>0,"generated enchantment lacks useful level scaling: "+d.get("id"));
                definitions++;var effects=d.getAsJsonObject("value").getAsJsonObject("effects");components.addAll(effects.keySet());collectTypes(effects,types);
            }
            var registry=compiler.access().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
            var nativeLoyalty=registry.get(net.minecraft.resources.Identifier.withDefaultNamespace("loyalty")).orElseThrow();
            var nativeRiptide=registry.get(net.minecraft.resources.Identifier.withDefaultNamespace("riptide")).orElseThrow();
            var loyalty=new java.util.ArrayList<net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment>>();
            var riptide=new java.util.ArrayList<net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment>>();
            for(var e:compiler.definitionView()){
                var d=e.getAsJsonObject();if(!d.has("artifact_profile"))continue;
                var holder=registry.get(net.minecraft.resources.Identifier.parse(d.get("id").getAsString())).orElseThrow();
                String source=d.get("artifact_profile").getAsString();
                if(source.equals("loyalty")){loyalty.add(holder);require(!net.minecraft.world.item.enchantment.Enchantment.areCompatible(holder,nativeRiptide),"generated loyalty accepts native riptide");}
                if(source.equals("riptide")){riptide.add(holder);require(!net.minecraft.world.item.enchantment.Enchantment.areCompatible(holder,nativeLoyalty),"generated riptide accepts native loyalty");}
            }
            for(var left:loyalty)for(var right:riptide)require(!net.minecraft.world.item.enchantment.Enchantment.areCompatible(left,right),"generated trident modes conflict lost");
            if(!loyalty.isEmpty()&&!riptide.isEmpty()){
                var copied=new net.minecraft.core.MappedRegistry<net.minecraft.world.item.enchantment.Enchantment>(net.minecraft.core.registries.Registries.ENCHANTMENT,com.mojang.serialization.Lifecycle.stable());
                for(var entry:registry.listElements().toList())copied.register(entry.key(),entry.value(),net.minecraft.core.RegistrationInfo.BUILT_IN);
                copied.bindAllTagsToEmpty();copied.freeze();
                for(var left:loyalty)for(var right:riptide){
                    var a=copied.get(left.unwrapKey().orElseThrow()).orElseThrow();var b=copied.get(right.unwrapKey().orElseThrow()).orElseThrow();
                    require(!net.minecraft.world.item.enchantment.Enchantment.areCompatible(a,b),"generated trident conflict lost after holder snapshot");
                }
            }

        }
        var wanted=Set.of("damage_protection","damage_immunity","damage","smash_damage_per_fallen_block","knockback","armor_effectiveness","post_attack","post_piercing_attack","hit_block","item_damage","equipment_drops","location_changed","tick","ammo_use","projectile_piercing","projectile_spawned","projectile_spread","projectile_count","trident_return_acceleration","fishing_time_reduction","fishing_luck_bonus","block_experience","mob_experience","repair_with_xp","attributes","crossbow_charge_time","trident_spin_attack_strength");
        var missing=new HashSet<String>();for(var name:wanted)if(!components.contains("minecraft:"+name))missing.add(name);
        require(missing.isEmpty(),"native generator component families unreachable: "+missing);
        for(var type:Set.of("add","multiply","set","remove_binomial","all_of","exponential","linear","clamped","fraction","levels_squared","exponent","lookup"))require(types.contains("minecraft:"+type),"native formula never generated: "+type);
        checks.add("96 unpublished native-codec catalogues cover useful native component families and scaling formulas: "+definitions+" generated enchantments");
    }
    private static void collectTypes(JsonElement e,Set<String> types){
        if(e.isJsonArray())for(var child:e.getAsJsonArray())collectTypes(child,types);
        else if(e.isJsonObject())for(var child:e.getAsJsonObject().entrySet()){
            if(child.getKey().equals("type")&&child.getValue().isJsonPrimitive())types.add(child.getValue().getAsString());collectTypes(child.getValue(),types);
        }
    }
    private static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
