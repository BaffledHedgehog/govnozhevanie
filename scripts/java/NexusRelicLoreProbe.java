package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.enchantment.Enchantment;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Localised transmitted tooltips, real published enchantments and production relic draws. */
public final class NexusRelicLoreProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();
    private final List<Object> examples=new ArrayList<>();
    private Map<String,String> english,russian;
    private int rendered,generated,enchants,longest;
    private static final Set<String> REMOVED=Set.of("login","respawn");
    public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{String error="";
        try{english=language("en_us");russian=language("ru_ru");run(server);}catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                "status",error.isEmpty()?"PASS":"FAIL","assertions",checks.size(),"checks",checks.stream().map(detail->{int colon=detail.indexOf(':');return colon<0?detail:detail.substring(0,colon);}).distinct().toList(),"error",error,"rendered_lines",rendered,"generated_relics",generated,"generated_enchantments",enchants,"longest_line",longest,"examples",examples))+"\n");}
        catch(Exception failure){throw new RuntimeException(failure);}
    });}
    private void run(MinecraftServer server) throws Exception {
        dev.govnoshevanie2.async.AsyncMapLootPreservationChecks.run(server.overworld(),checks);
        dev.govnoshevanie2.async.AsyncMapLootPreservationChecks.targets(server.overworld(),checks);
        ProjectileDuplicateChecks.run(server.overworld(),checks);
        NexusItemActionCooldownChecks.run(server,checks);
        NexusEnchantmentNormalizationChecks.run(checks);
        NexusEnchantmentNameChecks.run(checks,english,russian,this::render);
        NexusArmorBalanceChecks.run(server,checks);
        NexusBookLoreChecks.run(server,checks);
        NexusCarrierTriggerChecks.run(server,checks);
        NexusCustomMobRelicChecks.run(server,checks);
        NexusTeleportChecks.run(server,checks);
        NexusAbilityFeedbackChecks.run(server,checks);
        NexusRelicAppraisalEdgeChecks.run(server,checks);
        NexusRelicStrengthChecks.run(server,checks);
        ElectricArmorWearChecks.run(server,checks);
        passiveLocationAttributes();
        periodicIntervals();
        RelicDurabilityChecks.check(server,checks);
        artifactExplanations(server);
        for(var event:REMOVED){check(!NexusAbilityTriggers.allNames().contains(event),"removed trigger absent: "+event);
            check(!NexusAbilityTriggers.compatible(event,Items.DIAMOND_CHESTPLATE.getDefaultInstance())&&!NexusAbilityTriggers.compatible(event,Items.DIAMOND_PICKAXE.getDefaultInstance()),"removed trigger cannot activate: "+event);
            var old=new NexusAbility(event,Conditions.ALWAYS,List.of(effect(Kind.HEAL,Identifier.withDefaultNamespace("stone"))),20);
            var repaired=NexusRelicPolicy.ownerProtection(old);check((event.equals("respawn")?repaired.trigger().equals(event):!REMOVED.contains(repaired.trigger()))&&repaired.effects().equals(old.effects())&&repaired.cooldownTicks()==20,"legacy program preserved with removed trigger policy: "+event);
        }
        contextual(server);
        explicitRecipients();
        clampedOffsets(server);
        legacyActionRecipients(server);
        zeroBonuses();
        compactLayout();
        redesignedLayout(server);
        for(var kind:Kind.values()){
            var stack=Items.STICK.getDefaultInstance();var ability=new NexusAbility("use_air",new Conditions(.375,.1,.9,2,Flag.SNEAKING),List.of(effect(kind,id(kind))),61);
            var lines=NexusRelicLore.describe(stack,ability);validate(lines);check(lines.size()>=4,"full primitive description: "+kind);
        }
        for(var definition:NexusActiveActionCatalog.all()){
            var action=new ActionSpec(Kind.ACTIVE_ACTION,definition.id(),new Parameters(6.03,83,12.5,3));
            var rows=NexusActiveActionLore.describe(action);validate(rows);check(rows.size()>=3,"numeric compound description: "+definition.id());
        }
        var potion=effect(Kind.MOB_EFFECT,Identifier.withDefaultNamespace("resistance"));
        var levelRows=NexusRelicLore.action(potion.action());check(((TranslatableContents)levelRows.getFirst().getContents()).getArgs()[1].equals("7"),"fractional stored potion power displays actual integer level seven");
        var many=new ArrayList<Effect>();for(int i=1;i<=10;i++)many.add(new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,15),new TargetSpec(Target.SELF,Filter.LIVING),new ActionSpec(Kind.HEAL,Identifier.withDefaultNamespace("stone"),new Parameters(i,100,3,1))));
        var stack=Items.STICK.getDefaultInstance();stack.set(Content.NEXUS_ABILITY,new NexusAbility("tick_held",Conditions.ALWAYS,many,40));
        NexusArtifacts.applyArtifact(stack,new NexusArtifacts.Stats(1,0,0,0,1));var copy=stack.copy();NexusArtifacts.refreshClientLore(stack,copy,server);
        String text=plain(copy,russian);check(copy.get(DataComponents.LORE).lines().stream().filter(line->key(line).equals(NexusRelicLore.PREFIX+"heal")).count()==1&&text.contains("55"),"ten adjacent heals combine to55 without changing their saved execution");
        check(stack.get(Content.NEXUS_ABILITY).effects().equals(many),"description projection preserves all saved heal operations");
        check(copy.get(DataComponents.LORE).lines().stream().filter(line->key(line).equals(NexusRelicLore.PREFIX+"target.self")).count()==1,"identical multi-effect target is explained once");
        check(copy.get(DataComponents.LORE).lines().stream().filter(line->key(line).equals(NexusRelicLore.PREFIX+"trigger.periodic_interval")).count()==1,"periodic trigger states frequency once without a separate service row");
        var once=copy.get(DataComponents.LORE);NexusArtifacts.refreshClientLore(stack,copy,server);check(once.equals(copy.get(DataComponents.LORE)),"rebuilding transmitted lore is idempotent");
        var samples=List.of(Items.STICK,Items.DIAMOND_SWORD,Items.DIAMOND_AXE,Items.DIAMOND_PICKAXE,Items.DIAMOND_CHESTPLATE,Items.DIAMOND_LEGGINGS,Items.BOW,Items.CROSSBOW,Items.TRIDENT,Items.SHIELD,Items.APPLE,Items.SHEARS,Items.SPYGLASS,Items.ENDER_PEARL,Items.BLAZE_ROD,Items.DIAMOND_HELMET);
        int acceptedRelics=0,ordinaryCarriers=0;
        for(int i=0;i<320;i++){
            int depth=1+i%10;var relic=samples.get(i%samples.size()).getDefaultInstance();double unit=RandomSource.create(71891L*i+21).nextDouble();
            NexusArtifacts.rollLoot(relic,server,depth,unit,0);
            var ability=relic.get(Content.NEXUS_ABILITY);boolean artifact=NexusArtifacts.isArtifact(relic);
            var client=relic.copy();
            if(artifact){
                acceptedRelics++;check(ability!=null&&!REMOVED.contains(ability.trigger()),"production relic trigger valid: depth="+depth+" sample="+i);
                NexusArtifacts.refreshClientLore(relic,client,server);validate(client.get(DataComponents.LORE).lines());
                var previous=client.get(DataComponents.LORE);for(int repeat=0;repeat<3;repeat++)NexusArtifacts.refreshClientLore(relic,client,server);
                check(previous.equals(client.get(DataComponents.LORE)),"production client lore never accumulates: "+i);
            }else{
                ordinaryCarriers++;check(relic.getCount()==1&&ItemStack.isSameItemSameComponents(relic,net.minecraft.world.item.ItemStackTemplate.fromStack(relic.getItem().getDefaultInstance()).create()),"strict-budget exhaustion preserves exactly one ordinary native carrier without leftover generated properties: "+i);
            }
            var ops=server.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            var encoded=ItemStack.CODEC.encodeStart(ops,client).getOrThrow();var decoded=ItemStack.CODEC.parse(ops,encoded).getOrThrow();
            if(!ItemStack.isSameItemSameComponents(client,decoded)){
                var changed=new LinkedHashMap<String,Object>();var keys=new LinkedHashSet<>(client.getComponents().keySet());keys.addAll(decoded.getComponents().keySet());
                for(var component:keys)if(!Objects.equals(client.get(component),decoded.get(component)))changed.put(component.toString(),List.of(String.valueOf(client.get(component)),String.valueOf(decoded.get(component))));
                throw new AssertionError("native item/lore save round trip sample="+i+" carrier="+client.getItem()+" changes="+changed+" beforePatch="+client.getComponentsPatch()+" afterPatch="+decoded.getComponentsPatch());
            }
            check(true,"native item/lore save round trip: "+i);
            if(artifact){generated++;if(examples.size()<11)examples.add(Map.of("depth",depth,"item",relic.getItem().toString(),"program",NexusAbility.CODEC.encodeStart(JsonOps.INSTANCE,ability).getOrThrow(),"ru",client.get(DataComponents.LORE).lines().stream().map(line->render(line,russian)).toList()));}
        }
        check(acceptedRelics>0&&acceptedRelics+ordinaryCarriers==320,"production draws retain nonzero real relic/lore coverage while ordinary exhausted carriers also pass native codec: accepted="+acceptedRelics+" ordinary="+ordinaryCarriers);
        for(int profileIndex=0;profileIndex<8;profileIndex++){
            var profile=NexusProfile.create(910000+profileIndex,879181L+profileIndex*7919L,910000+profileIndex,profileIndex);
            var compiler=new NexusCompiler(server,profile);var ids=new ArrayList<String>();NexusEnchantmentGenerator.generate(compiler,profile,ids);compiler.sealEnchantments();
            var definitions=compiler.definitionView();NexusArtifacts.registerDefinitions(server,definitions);
            for(var saved:definitions){var entry=saved.getAsJsonObject();if(!entry.get("registry").getAsString().equals("minecraft:enchantment"))continue;
                for(var component:entry.getAsJsonObject("value").getAsJsonObject("effects").entrySet()){
                    if(component.getKey().equals("minecraft:attributes")){
                        var attributes=new HashSet<String>();
                        for(var modifier:component.getValue().getAsJsonArray())check(attributes.add(modifier.getAsJsonObject().get("attribute").getAsString()),"fresh passive attribute modifier is semantically distinct");
                    }else check(!component.getValue().isJsonArray()||component.getValue().getAsJsonArray().size()<=1,"fresh enchantment does not repeat the same component: "+component.getKey());
                }
            }
            for(var d:definitions){var entry=d.getAsJsonObject();if(entry.get("registry").getAsString().equals("govnoshevanie2:enchantment_program"))NexusPrograms.install(server,Identifier.parse(entry.get("id").getAsString()),NexusPrograms.decode(entry.get("value")));}
            var access=compiler.access();
            var generatedNames=new HashSet<Component>();
            for(var id:ids){
                var holder=access.lookupOrThrow(Registries.ENCHANTMENT).get(Identifier.parse(id)).orElseThrow();
                check(generatedNames.add(holder.value().description()),"fresh generated enchantment names are distinct within one Nexus");
                var book=Items.ENCHANTED_BOOK.getDefaultInstance();var levels=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);levels.set(holder,Math.max(1,holder.value().getMaxLevel()));book.set(DataComponents.STORED_ENCHANTMENTS,levels.toImmutable());
                NexusArtifacts.applyArtifact(book,new NexusArtifacts.Stats(1,0,0,0,1));
                Map<PacketContext.ReadKey<?>,Object> contextValues=new IdentityHashMap<>();contextValues.put(PacketContext.SERVER_INSTANCE,server);contextValues.put(PacketContext.REGISTRY_ACCESS,access);
                contextValues.put(PacketContext.CONNECTION,new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND));
                PacketContext context=new PacketContext(){@SuppressWarnings("unchecked")public <T>T get(ReadKey<T> key){return (T)contextValues.get(key);}public <T>void set(Key<T> key,T value){contextValues.put(key,value);}};
                var client=PolymerItemUtils.getPolymerItemStack(book,context,access);var lore=client.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines();validate(lore);
                if(enchants<3)examples.add(Map.of("generated_enchantment",id,"ru",lore.stream().map(line->render(line,russian)).toList()));
                check(lore.stream().noneMatch(NexusRelicLoreProbe::enchantmentHeader),"actual Polymer conversion does not duplicate native enchantment names or levels: "+id);
                check(client.getOrDefault(DataComponents.TOOLTIP_DISPLAY,TooltipDisplay.DEFAULT).shows(DataComponents.STORED_ENCHANTMENTS)
                        &&!client.getOrDefault(DataComponents.STORED_ENCHANTMENTS,ItemEnchantments.EMPTY).isEmpty(),
                        "actual Polymer conversion retains a visible native enchantment list: "+id);
                var description=NexusRelicLore.enchantmentRows(NexusEnchantmentLore.describe(
                        NexusJson.encode(Enchantment.DIRECT_CODEC,holder.value(),access).getAsJsonObject(),levels.getLevel(holder),
                        program->{var parsed=Identifier.tryParse(program);return parsed==null?null:NexusPrograms.get(server,parsed);}));
                check(!description.isEmpty()&&containsDescriptions(lore,description),"actual Polymer conversion retains every generated enchantment effect description: "+id);
                savedEnchantmentLore(server,book,holder.value().description(),Enchantment.getFullname(holder,levels.getLevel(holder)),levels.getLevel(holder),description,id);
                if(enchants==0)duplicateEnchantmentLists(server,book);
                check(lore.stream().noneMatch(line->key(line).equals(NexusEnchantmentLore.PREFIX+"unsupported")||key(line).equals(NexusEnchantmentLore.PREFIX+"program_unavailable")),"every fresh enchantment effect has a concrete description: "+id);
                var ops=access.createSerializationContext(JsonOps.INSTANCE);ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,client).getOrThrow()).getOrThrow();enchants++;
            }
        }
        check(enchants>=40,"bounded generation covers many native enchantment definitions");
        JsonObject direct=JsonParser.parseString("{\"effects\":{\"minecraft:crossbow_charge_time\":{\"type\":\"minecraft:multiply\",\"factor\":0.75}}}").getAsJsonObject();
        var rows=NexusEnchantmentLore.describe(direct,3,id->null);validate(rows);check(rows.stream().anyMatch(row->render(row,russian).contains("×0.75")),"direct non-array enchantment components are described");
        check(NexusRelicLore.n(.000000123).contains("1.23")&&!NexusRelicLore.n(.000000123).equals("0"),"tiny positive values remain visible");
        var combined=JsonParser.parseString("{\"effects\":{\"minecraft:post_attack\":[{\"effect\":{\"type\":\"minecraft:all_of\",\"effects\":[{\"type\":\"minecraft:ignite\",\"duration\":2},{\"type\":\"minecraft:damage_entity\",\"min_damage\":3,\"max_damage\":4}]}}]}}").getAsJsonObject();
        var compound=NexusEnchantmentLore.describe(combined,1,id->null);validate(compound);
        check(compound.stream().filter(row->key(row).equals(NexusEnchantmentLore.PREFIX+"event")).count()==1&&compound.size()==3,"compound enchantment keeps both effects with a single event heading");
    }
    private void savedEnchantmentLore(MinecraftServer server,ItemStack fresh,Component name,Component fullName,int level,List<Component> descriptions,String id){
        var saved=fresh.copy();var notes=Component.literal("Retain user notes");
        var oldHeader=Content.description(NexusEnchantmentLore.PREFIX+"header",name,level);
        var oldRows=new ArrayList<>(saved.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines());
        oldRows.add(notes);oldRows.add(oldHeader);
        oldRows.add(Component.empty().append(oldHeader));
        oldRows.add(Component.translatable("chat.type.text",oldHeader,Component.literal("obsolete")));
        var literalNote=Component.literal(render(fullName,russian));
        var vanillaNote=Component.translatable("enchantment.minecraft.unbreaking");
        var customNote=Component.translatable("chat.type.text",name.copy(),Component.literal("Keep this custom note"));
        var staleLevel=name.copy().append(" ").append(Component.translatable("enchantment.level."+(level>1?level-1:level+1)));
        oldRows.add(fullName.copy());oldRows.add(name.copy());oldRows.add(Component.empty().append(fullName.copy()));
        oldRows.add(staleLevel);
        oldRows.add(literalNote);oldRows.add(vanillaNote);oldRows.add(customNote);
        saved.set(DataComponents.LORE,new ItemLore(oldRows));var before=saved.copy();var client=saved.copy();
        NexusArtifacts.refreshClientLore(saved,client,server);
        var lore=client.get(DataComponents.LORE).lines();
        check(!lore.contains(fullName)&&!lore.contains(name)&&!lore.contains(Component.empty().append(fullName.copy())),"cached structured native generated names removed from lore: "+id);
        check(!lore.contains(staleLevel),"cached native generated name with obsolete anvil level removed: "+id);
        check(lore.contains(literalNote)&&lore.contains(vanillaNote)&&lore.contains(customNote),"literal and arbitrary user notes and vanilla names remain: "+id);
        check(lore.stream().noneMatch(NexusRelicLoreProbe::enchantmentHeader),"old direct/sibling/argument enchantment headers are removed from transmitted lore: "+id);
        check(lore.contains(notes)&&containsDescriptions(lore,descriptions),"old relic retains user notes and generated effect descriptions: "+id);
        check(Objects.equals(saved.get(DataComponents.ENCHANTMENTS),client.get(DataComponents.ENCHANTMENTS))
                &&Objects.equals(saved.get(DataComponents.STORED_ENCHANTMENTS),client.get(DataComponents.STORED_ENCHANTMENTS))
                &&Objects.equals(saved.get(DataComponents.TOOLTIP_DISPLAY),client.get(DataComponents.TOOLTIP_DISPLAY)),
                "native enchantment components and tooltip visibility remain unchanged: "+id);
        check(ItemStack.isSameItemSameComponents(saved,before),"saved relic and enchantment levels are never mutated by tooltip refresh: "+id);
        var once=client.get(DataComponents.LORE);NexusArtifacts.refreshClientLore(saved,client,server);
        check(once.equals(client.get(DataComponents.LORE)),"saved relic header cleanup remains idempotent: "+id);
        var hidden=saved.copy();hidden.set(DataComponents.TOOLTIP_DISPLAY,TooltipDisplay.DEFAULT
                .withHidden(DataComponents.STORED_ENCHANTMENTS,true).withHidden(DataComponents.ATTRIBUTE_MODIFIERS,true));
        NexusArtifacts.refreshClientLore(saved,hidden,server);
        var display=hidden.get(DataComponents.TOOLTIP_DISPLAY);
        check(display.shows(DataComponents.STORED_ENCHANTMENTS)&&!display.shows(DataComponents.ATTRIBUTE_MODIFIERS)
                &&!display.hideTooltip(),"legacy hidden native enchantment list is restored without unhiding unrelated tooltip components: "+id);
        check(Objects.equals(saved.get(DataComponents.STORED_ENCHANTMENTS),hidden.get(DataComponents.STORED_ENCHANTMENTS)),
                "unhiding the native enchantment list preserves its levels and holders: "+id);
    }

    private void periodicIntervals(){
        int[] cooldowns={8,20,21,61,200};long[] expected={20,20,40,80,200};
        var source=Items.STICK.getDefaultInstance();
        var effect=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,4),new TargetSpec(Target.SELF,Filter.LIVING),
                new ActionSpec(Kind.HEAL,Identifier.withDefaultNamespace("stone"),new Parameters(2,20,0,1)));
        var rare=new Conditions(.5,0,1,0,Flag.ANY);
        for(String event:NexusAbilityTriggers.allNames())if(NexusAbilityTriggers.periodicEvent(event))for(int i=0;i<cooldowns.length;i++){
            var rows=NexusRelicLore.describe(source,new NexusAbility(event,rare,List.of(effect),cooldowns[i]));validate(rows);
            check(NexusAbilityTriggers.minimumTimerTicks(cooldowns[i])==expected[i],"native twenty-tick opportunity rounds timer cooldown correctly: "+cooldowns[i]);
            var heading=rows.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"trigger.periodic_interval")).toList();
            check(heading.size()==1&&render(heading.getFirst(),russian).contains(NexusRelicLore.n(expected[i]/20.0)),"one actual minimum interval in periodic heading: "+event+"/"+cooldowns[i]);
            check(rows.stream().noneMatch(row->Set.of(NexusRelicLore.PREFIX+"cooldown",NexusRelicLore.PREFIX+"period",NexusRelicLore.PREFIX+"trigger.periodic").contains(key(row))),"periodic timer never repeats a separate cooldown or old one-second heading");
            check(rows.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"chance")).count()==1,"periodic chance remains separate from the minimum success interval");
        }
        var manual=NexusRelicLore.describe(source,new NexusAbility("use_air",rare,List.of(effect),61));validate(manual);
        check(manual.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"cooldown")).count()==1&&manual.stream().noneMatch(row->key(row).equals(NexusRelicLore.PREFIX+"trigger.periodic_interval")),"manual action retains its own cooldown instead of timer rounding");
        for(int ticks:new int[]{8,20,21,61,200}){
            var definition=NexusJson.object("effects",NexusJson.object("minecraft:tick",NexusJson.array(NexusJson.object(
                    "effect",NexusJson.object("type","minecraft:ignite","duration",2),
                    "requirements",NexusJson.object("type","minecraft:all_of","terms",NexusJson.array(
                            NexusJson.object("type","minecraft:entity_properties","entity","this","predicate",NexusJson.object("minecraft:periodic_tick",ticks)),
                            NexusJson.object("type","minecraft:random_chance","chance",.5)))))));
            var raw=NexusEnchantmentLore.describe(definition,1,ignored->null);var rows=NexusRelicLore.enchantmentRows(raw);validate(rows);
            check(raw.stream().filter(row->key(row).equals(NexusEnchantmentLore.PREFIX+"event")).count()==1&&rows.stream().noneMatch(row->key(row).equals(NexusEnchantmentLore.PREFIX+"period")),"native enchantment tick combines its real cadence into one event heading: "+ticks);
            check(render(raw.getFirst(),russian).contains(NexusRelicLore.n(ticks/20.0))&&raw.stream().anyMatch(row->key(row).equals(NexusEnchantmentLore.PREFIX+"chance")),"native tick heading keeps its exact native cadence and separate chance");
        }
    }
    private void passiveLocationAttributes(){
        var attribute=NexusJson.object("type","minecraft:attribute","id","govnoshevanie2:probe/passive_location",
                "attribute","minecraft:movement_speed","amount",.2,"operation","add_multiplied_base");
        var entry=NexusJson.object("effect",attribute);
        var definition=NexusJson.object("effects",NexusJson.object("minecraft:location_changed",NexusJson.array(entry)));
        var saved=definition.deepCopy();
        var rows=NexusRelicLore.enchantmentRows(NexusEnchantmentLore.describe(definition,1,ignored->null));validate(rows);
        check(rows.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"enchantment_passive")).count()==1
                &&rows.stream().noneMatch(row->key(row).equals(NexusEnchantmentLore.PREFIX+"event"))
                &&rows.stream().anyMatch(row->key(row).equals(NexusRelicLore.PREFIX+"attribute.base")),
                "unconditional location attribute is a passive bonus without a false movement-tick event");
        check(definition.equals(saved),"passive location projection preserves the published native definition");
        entry.add("requirements",NexusJson.object("type","minecraft:random_chance","chance",.5));
        var conditional=NexusEnchantmentLore.describe(definition,1,ignored->null);validate(conditional);
        check(conditional.stream().anyMatch(row->key(row).equals(NexusEnchantmentLore.PREFIX+"event"))
                &&conditional.stream().anyMatch(row->key(row).equals(NexusEnchantmentLore.PREFIX+"chance")),
                "conditional location attribute retains its actual block-cell event and chance");
        var mixed=NexusJson.object("effects",NexusJson.object("minecraft:location_changed",NexusJson.array(
                NexusJson.object("effect",NexusJson.object("type","minecraft:all_of","effects",NexusJson.array(attribute,
                        NexusJson.object("type","minecraft:ignite","duration",2)))))));
        var mixedRows=NexusEnchantmentLore.describe(mixed,1,ignored->null);validate(mixedRows);
        check(mixedRows.stream().anyMatch(row->key(row).equals(NexusEnchantmentLore.PREFIX+"event")),"mixed location actions are not mislabeled as permanent attributes");
        check(russian.get(NexusEnchantmentLore.PREFIX+"immune").equals("\u041f\u043e\u043b\u043d\u043e\u0441\u0442\u044c\u044e \u043f\u0440\u0435\u0434\u043e\u0442\u0432\u0440\u0430\u0449\u0430\u0435\u0442 \u0432\u0445\u043e\u0434\u044f\u0449\u0438\u0439 \u0443\u0440\u043e\u043d.")
                &&english.get(NexusEnchantmentLore.PREFIX+"immune").equals("Completely prevents incoming damage."),"immunity lore explicitly describes incoming damage");
    }
    private void explicitRecipients(){
        var source=Items.STICK.getDefaultInstance();
        var params=new Parameters(2,60,3,1);var action=new ActionSpec(Kind.EXTINGUISH,Identifier.withDefaultNamespace("stone"),params);
        for(var mode:List.of(Target.SELF,Target.DIRECT,Target.NEAREST,Target.ALL))for(var event:List.of("use_air","use_entity","attack_entity","hurt")){
            var effect=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,12),new TargetSpec(mode,Filter.PLAYER),action);
            var ability=new NexusAbility(event,Conditions.ALWAYS,List.of(effect),20);
            var rows=NexusRelicLore.describe(source,ability);validate(rows);
            var line=rows.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"extinguish")).findFirst().orElseThrow();
            String rendered=render(line,russian),all=String.join("\n",rows.stream().map(row->render(row,russian)).toList());
            check(rendered.contains(russian.get(NexusRelicLore.PREFIX+"extinguish"))&&!inlineRecipient(line),"green extinguish action does not duplicate its separate recipient");
            if(mode==Target.SELF)check(rows.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"target.self")).count()==1,"self recipient remains explicit once in gray context");
            else if(mode==Target.DIRECT&&!event.equals("use_air")){
                String target=event.equals("use_entity")?"used_entity":event.equals("hurt")?"attacker":"hit_entity";
                check(all.contains(render(Component.translatable(NexusRelicLore.PREFIX+"target."+target),russian)),"direct gray context identifies the actual event entity: "+event);
                check(rows.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"direct_fallback")).count()==1,"direct fallback is retained once for missing removed or mismatched event entity");
            }else check(all.contains(render(NexusRelicLore.label("filter","player"),russian))&&all.contains("12"),"gray search context retains its filter and range");
            check(ability.effects().equals(List.of(effect)),"recipient projection leaves the program intact");
        }
        distinctContextRows();
    }
    private static boolean inlineRecipient(Component line){
        if(!(line.getContents() instanceof TranslatableContents tr))return false;
        if(tr.getKey().equals(NexusRelicLore.PREFIX+"recipient"))return true;
        for(var arg:tr.getArgs())if(arg instanceof Component child&&inlineRecipient(child))return true;
        return line.getSiblings().stream().anyMatch(NexusRelicLoreProbe::inlineRecipient);
    }
    private void distinctContextRows(){
        var point=new PositionSpec(Position.NEAREST,0,0,0,16.93);
        var target=new TargetSpec(Target.POINT,Filter.ANY);
        var rain=new Effect(point,target,new ActionSpec(Kind.RAIN,Identifier.withDefaultNamespace("stone"),new Parameters(1,119,0,1)));
        var thunder=new Effect(point,target,new ActionSpec(Kind.THUNDER,Identifier.withDefaultNamespace("stone"),new Parameters(1,119,0,1)));
        for(var effects:List.of(List.of(rain),List.of(rain,thunder))){
            var rows=NexusRelicLore.describe(Items.STICK.getDefaultInstance(),new NexusAbility("use_block",Conditions.ALWAYS,effects,20));validate(rows);
            var contexts=rows.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"position.nearest")).toList();
            check(contexts.size()==1&&Objects.equals(contexts.getFirst().getStyle().getColor(),net.minecraft.network.chat.TextColor.fromRgb(0xAAAAAA))&&render(contexts.getFirst(),russian).contains("16.93"),"nearest weather location retains exact range once in gray, including shared context");
            for(var row:rows)if(Set.of(NexusRelicLore.PREFIX+"rain",NexusRelicLore.PREFIX+"thunder").contains(key(row)))
                check(!inlineRecipient(row)&&render(row,russian).contains("5.95")&&!render(row,russian).contains("16.93"),"green weather action retains duration without repeating the gray nearest location");
        }
        var self=new PositionSpec(Position.SELF_FEET,0,0,0,12);
        var clear=new Effect(self,new TargetSpec(Target.FARTHEST,Filter.UNDEAD),new ActionSpec(Kind.CLEAR_ALL_EFFECTS,Identifier.withDefaultNamespace("stone"),new Parameters(1,20,0,1)));
        var push=new Effect(self,new TargetSpec(Target.FARTHEST,Filter.ITEM),new ActionSpec(Kind.PUSH,Identifier.withDefaultNamespace("stone"),new Parameters(2,20,0,1)));
        var rows=NexusRelicLore.describe(Items.STICK.getDefaultInstance(),new NexusAbility("tick_rain",Conditions.ALWAYS,List.of(clear,push),20));validate(rows);
        check(rows.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"target.range.self")).count()==2,"wet periodic effects retain their different undead/item farthest recipients separately");
        check(rows.stream().noneMatch(NexusRelicLoreProbe::inlineRecipient),"wet periodic green effects never duplicate their gray filter and range");
        for(String filter:List.of("undead","item"))check(rows.stream().anyMatch(row->key(row).equals(NexusRelicLore.PREFIX+"target.range.self")&&render(row,russian).contains(render(NexusRelicLore.label("filter",filter),russian))&&render(row,russian).contains("12")),"farthest gray context preserves filter and range: "+filter);
    }
    private static boolean containsDescriptions(List<Component> lore,List<Component> descriptions){
        return descriptions.stream().allMatch(expected->lore.stream().anyMatch(line->line.equals(expected)
                ||line.getContents() instanceof TranslatableContents tr&&tr.getKey().equals(NexusEnchantmentLore.PREFIX+"book.line")
                &&tr.getArgs().length==1&&tr.getArgs()[0] instanceof Component body&&body.equals(expected)));
    }
    private void legacyActionRecipients(MinecraftServer server){
        var program=new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("extinguish",1,20)),1);
        var use=NexusRelicLore.enchantmentRows(NexusEnchantmentLore.itemProgram(program,1,1,false),false);validate(use);
        check(use.stream().anyMatch(row->render(row,russian).contains("\u0422\u0443\u0448\u0435\u043d\u0438\u0435 \u043e\u0433\u043d\u044f (\u0412\u043b\u0430\u0434\u0435\u043b\u0435\u0446)")),
                "legacy air-use extinguish explicitly names the owner");
        var attack=NexusRelicLore.enchantmentRows(NexusEnchantmentLore.itemProgram(program,1,1,true),false);validate(attack);
        check(attack.stream().anyMatch(row->render(row,russian).contains("\u043f\u043e\u043f\u0430\u043b\u0438")),"legacy attack extinguish identifies the hit entity");
        var level=server.overworld();var owner=net.minecraft.world.entity.EntityTypes.ARMOR_STAND.create(level,net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        var other=net.minecraft.world.entity.EntityTypes.ARMOR_STAND.create(level,net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        owner.setRemainingFireTicks(100);other.setRemainingFireTicks(100);program.applyAction(level,owner,owner,owner.position());
        check(owner.getRemainingFireTicks()<=0&&other.getRemainingFireTicks()>0,"actual legacy self-use only extinguishes the passed owner");
        owner.setRemainingFireTicks(100);program.applyAction(level,owner,other,other.position());
        check(owner.getRemainingFireTicks()>0&&other.getRemainingFireTicks()<=0,"actual legacy entity-use extinguishes that entity instead");
        var typed=new NexusAbility("attack_entity",Conditions.ALWAYS,List.of(new Effect(new PositionSpec(Position.TARGET,0,0,0,12),
                new TargetSpec(Target.DIRECT,Filter.LIVING),new ActionSpec(Kind.HEAL,Identifier.withDefaultNamespace("stone"),new Parameters(2,20,0,1)))),20);
        var typedRows=NexusRelicLore.describe(Items.STICK.getDefaultInstance(),typed);validate(typedRows);
        check(typedRows.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"target.hit_entity"))
                .noneMatch(row->render(row,russian).contains("\u0416\u0438\u0432\u044b\u0435 \u0441\u0443\u0449\u0435\u0441\u0442\u0432\u0430")),
                "direct living target no longer repeats an implicit living-creature qualifier");
    }
    private void clampedOffsets(MinecraftServer server){
        var saved=NexusJson.object("mode","local_offset","x",.06262,"y",-.999,"z",Math.nextDown(1d),"range",16);
        var position=PositionSpec.CODEC.parse(JsonOps.INSTANCE,saved).getOrThrow();
        check(position.x()==0&&position.y()==0&&position.z()==0&&position.range()==16,
                "saved sub-block offsets decode to zero without changing search range");
        var kept=new PositionSpec(Position.LOCAL_OFFSET,-1,1,1.25,16);
        check(kept.x()==-1&&kept.y()==1&&kept.z()==1.25,"offset boundaries preserve whole-block and larger values");
        var actor=net.minecraft.world.entity.EntityTypes.ARMOR_STAND.create(server.overworld(),net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        actor.setPos(8,80,8);
        check(NexusAbilityRuntime.position(position,actor,null,actor.position()).distanceToSqr(actor.position().add(actor.getLookAngle().scale(position.range())))<1e-12,
                "actual runtime position uses the clamped offsets");
        var ability=new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(position,new TargetSpec(Target.POINT,Filter.ANY),
                new ActionSpec(Kind.PARTICLES,Identifier.withDefaultNamespace("stone"),new Parameters(2,20,1,1)))),20);
        var rows=NexusRelicLore.describe(Items.STICK.getDefaultInstance(),ability);validate(rows);
        check(rows.stream().noneMatch(row->key(row).equals(NexusRelicLore.PREFIX+"offset.axes")),
                "zeroed offsets produce no displacement lore line");
    }
    private void duplicateEnchantmentLists(MinecraftServer server,ItemStack book){
        var enchantments=book.get(DataComponents.STORED_ENCHANTMENTS);
        var holder=enchantments.keySet().iterator().next();int level=enchantments.getLevel(holder);
        var vanilla=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.UNBREAKING);
        for(var item:List.of(Items.ENCHANTED_BOOK,Items.TRIDENT)){
            var source=item.getDefaultInstance();
            var primary=source.is(Items.ENCHANTED_BOOK)?DataComponents.STORED_ENCHANTMENTS:DataComponents.ENCHANTMENTS;
            var secondary=source.is(Items.ENCHANTED_BOOK)?DataComponents.ENCHANTMENTS:DataComponents.STORED_ENCHANTMENTS;
            source.set(primary,enchantments);var baseline=source.copy();NexusArtifacts.refreshClientLore(source,baseline,server);
            var extras=new ItemEnchantments.Mutable(enchantments);extras.set(vanilla,3);source.set(secondary,extras.toImmutable());
            var before=source.copy();var client=source.copy();NexusArtifacts.refreshClientLore(source,client,server);
            check(Objects.equals(client.get(primary),enchantments),"native preferred enchantment list remains intact for "+item);
            check(client.get(secondary).getLevel(holder)==0&&client.get(secondary).getLevel(vanilla)==3,
                    "only identical generated ID/level is removed from the secondary client list for "+item);
            check(Objects.equals(client.get(DataComponents.LORE),baseline.get(DataComponents.LORE)),
                    "duplicate native-list entry does not repeat effect descriptions for "+item);
            check(ItemStack.isSameItemSameComponents(source,before),"dual native-list projection never mutates authoritative item for "+item);
            var lore=client.get(DataComponents.LORE);NexusArtifacts.refreshClientLore(source,client,server);
            check(Objects.equals(lore,client.get(DataComponents.LORE)),"dual native-list projection remains idempotent for "+item);
            int different=level>1?level-1:level+1;extras.set(holder,different);source.set(secondary,extras.toImmutable());
            client=source.copy();NexusArtifacts.refreshClientLore(source,client,server);
            check(client.get(secondary).getLevel(holder)==different,
                    "different native enchantment levels are never silently discarded for "+item);
        }
    }
    private static boolean enchantmentHeader(Component line){
        if(line.getContents() instanceof TranslatableContents tr){
            if(tr.getKey().equals(NexusEnchantmentLore.PREFIX+"header"))return true;
            for(var argument:tr.getArgs())if(argument instanceof Component child&&enchantmentHeader(child))return true;
        }
        return line.getSiblings().stream().anyMatch(NexusRelicLoreProbe::enchantmentHeader);
    }
    private void artifactExplanations(MinecraftServer server) {
        ArtifactRarityChecks.run(this::check);
        for(var stat:ArtifactStats.catalog())for(boolean relative:new boolean[]{false,true})for(double strength:new double[]{.25,1,2,4,8,16,64,65}) {
            double value=stat.rolledBase(1,relative)*Math.sqrt(strength);
            var compact=ArtifactStatLore.describe(stat.id(),value,relative);validate(compact);
            check(compact.size()==1&&key(compact.getFirst()).equals("artifact.stat_line"),"one compact line per artifact stat: "+stat.id());
            var tr=(TranslatableContents)compact.getFirst().getContents();
            check(color((Component)tr.getArgs()[0])==0xFFFFFF,"artifact attribute name remains white: "+stat.id());
            var number=((Component)tr.getArgs()[1]).getSiblings().getFirst();
            check(color(number)==color(Component.empty().withStyle(NexusArtifacts.qualityColor(ArtifactStatLore.strength(stat.id(),value,relative)))),"artifact number uses normalized relic rarity palette: "+stat.id());
        }
        var mixed=ArtifactStatLore.row("max_health",1d,17d);
        var values=(Component)((TranslatableContents)mixed.getContents()).getArgs()[1];
        check(values.getSiblings().size()==3&&color(values.getSiblings().getFirst())==0xAAAAAA&&color(values.getSiblings().getLast())==0xFF5555,"flat and relative bonuses keep independent colors on one row");
        var old=ArtifactItems.create(6.2,89191);var saved=old.copy();
        var lines=new ArrayList<>(old.get(DataComponents.LORE).lines());
        lines.removeIf(row->key(row).startsWith(ArtifactStatLore.PREFIX)||key(row).startsWith("artifact.activation"));
        lines.add(Content.description("artifact.main",Component.translatable("artifact.stat.max_health"),"+4"));
        lines.add(Content.description("artifact.effect.max_health","4","400","0","5","4","0","4"));
        lines.add(Content.description("artifact.relative_requires_flat"));
        old.set(DataComponents.LORE,new ItemLore(lines));
        var before=old.copy();var nativeClient=PolymerItemUtils.getPolymerItemStack(old,PacketContext.get(),server.registryAccess());
        var projected=nativeClient.get(DataComponents.LORE).lines();validate(projected);
        check(projected.stream().anyMatch(row->render(row,russian).equals(russian.get("artifact.activation"))),"saved artifact projection explains bag activation immediately");
        check(projected.stream().filter(row->key(row).equals("artifact.stat_line")).count()==ArtifactItems.bonuses(saved).keySet().stream().map(ArtifactStats::canonical).distinct().count(),"saved artifact projection has exactly one row per attribute");
        check(projected.stream().noneMatch(row->key(row).startsWith(ArtifactStatLore.PREFIX)||key(row).equals("artifact.main")||key(row).equals("artifact.sub")||key(row).equals("artifact.relative_requires_flat")),"artifact projection removes all generic per-stat explanations and duplicate headers");
        var upgraded=old.copy();var baseBonuses=ArtifactItems.bonuses(upgraded);
        net.minecraft.world.item.component.CustomData.update(DataComponents.CUSTOM_DATA,upgraded,root->{var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.putDouble("value",ArtifactProgression.maximum(ArtifactItems.original(old)));root.put("gv2_passive_artifact",tag);});
        ArtifactItems.refresh(upgraded);var grown=ArtifactItems.bonuses(upgraded);
        String main=old.getOrDefault(DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_passive_artifact").getStringOr("stat_0","");
        String mainKey=baseBonuses.containsKey(main)?main:main+"%";
        check(ArtifactItems.level(upgraded)==20&&grown.get(mainKey)>baseBonuses.get(mainKey),"native artifact upgrade raises sealed main bonus at level20");
        check(NexusArtifacts.qualityColor(ArtifactStatLore.strength(main,baseBonuses.get(mainKey),mainKey.endsWith("%")))!=NexusArtifacts.qualityColor(ArtifactStatLore.strength(main,grown.get(mainKey),mainKey.endsWith("%"))),"artifact upgrade recomputes main stat rarity hue");
        check(ItemStack.isSameItemSameComponents(old,before)&&ArtifactItems.bonuses(old).equals(ArtifactItems.bonuses(saved)),"tooltip refresh changes neither sealed bonuses nor authoritative saved lore");
        var preview=ArtifactItems.craftingPreview(6.2,89191);
        var previewWire=PolymerItemUtils.getPolymerItemStack(preview,PacketContext.get(),server.registryAccess());
        check(previewWire.get(DataComponents.LORE).lines().size()==1&&key(previewWire.get(DataComponents.LORE).lines().getFirst()).equals("artifact.value"),"crafting projection still hides all sealed stat rolls and activation text");
        var action=new NexusAbility("hurt_projectile",Conditions.ALWAYS,List.of(new Effect(new PositionSpec(Position.TARGET,0,0,0,12),new TargetSpec(Target.DIRECT,Filter.LIVING),new ActionSpec(Kind.HEAL,Identifier.withDefaultNamespace("stone"),new Parameters(6,200,0,1)))),20);
        var ordered=NexusRelicLore.describe(Items.STICK.getDefaultInstance(),action);
        check(key(ordered.getFirst()).equals(NexusRelicLore.PREFIX+"trigger"),"relic first shows its concrete activation action");
        int target=-1,effect=-1;for(int i=0;i<ordered.size();i++){if(key(ordered.get(i)).startsWith(NexusRelicLore.PREFIX+"target"))target=i;if(key(ordered.get(i)).equals(NexusRelicLore.PREFIX+"heal"))effect=i;}
        check(target>effect&&effect>0,"relic groups trigger, effect, then recipient details");
        var relic=Items.DIAMOND_SWORD.getDefaultInstance();relic.set(Content.NEXUS_ABILITY,action);
        NexusArtifacts.applyArtifact(relic,new NexusArtifacts.Stats(0,0,0,0,1));
        var relicWire=PolymerItemUtils.getPolymerItemStack(relic,PacketContext.get(),server.registryAccess());
        String scope=render(ordered.getFirst(),russian);
        check(relicWire.get(DataComponents.LORE).lines().stream().filter(row->render(row,russian).equals(scope)).count()==1,"actual Polymer wrappers do not duplicate relic activation/effect rows");
        examples.add(Map.of("passive_artifact",projected.stream().map(row->render(row,russian)).toList()));
    }
    private void zeroBonuses(){
        var numeric=Set.of("damage","magic_damage","heal","absorption","launch","active.push","active.pull","active.down",
                "active.mod_flat","active.mod_percent","attribute.add","attribute.base","attribute.total","active.repair");
        for(var definition:NexusActiveActionCatalog.all()){
            var stack=Items.STICK.getDefaultInstance();
            var action=new ActionSpec(Kind.ACTIVE_ACTION,definition.id(),new Parameters(8,200,12,1));
            var effect=new Effect(new PositionSpec(Position.AIM,0,0,0,16),new TargetSpec(Target.POINT,Filter.ANY),action);
            stack.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(effect),20));
            NexusRelicAppraisal.calibrate(stack,0,100);
            var calibrated=stack.get(Content.NEXUS_ABILITY).effects().getFirst().action();
            check(calibrated.parameters().power()>=NexusRelicPolicy.minimumPower(action),"lowest-budget active floor: "+definition.id());
            for(double power:new double[]{0,calibrated.parameters().power()}){
                var rows=NexusActiveActionLore.describe(new ActionSpec(Kind.ACTIVE_ACTION,definition.id(),new Parameters(power,200,12,1)));validate(rows);
                for(var row:rows)if(row.getContents() instanceof TranslatableContents tr&&numeric.contains(tr.getKey().replace(NexusRelicLore.PREFIX,""))){
                    int index=tr.getKey().endsWith("mod_flat")||tr.getKey().endsWith("mod_percent")?1:0;
                    check(Double.parseDouble(tr.getArgs()[index].toString())!=0,"no zero bonus line for saved/calibrated active: "+definition.id());
                }
            }
        }
        for(var kind:List.of(Kind.HEAL,Kind.DAMAGE,Kind.MAGIC_DAMAGE,Kind.ABSORPTION,Kind.ATTRIBUTE,Kind.ATTR_ADD,Kind.ATTR_MULTIPLY_TOTAL,Kind.XP,Kind.REPAIR)){
            var rows=NexusRelicLore.action(new ActionSpec(kind,id(kind),new Parameters(0,200,12,1)));validate(rows);
            check(rows.size()==1&&key(rows.getFirst()).equals(NexusRelicLore.PREFIX+"inactive_effect"),"saved zero primitive honestly marked inactive: "+kind);
        }
        var levelOne=NexusRelicLore.action(new ActionSpec(Kind.MOB_EFFECT,Identifier.withDefaultNamespace("resistance"),new Parameters(0,200,12,1)));
        check(key(levelOne.getFirst()).equals(NexusRelicLore.PREFIX+"potion")&&((TranslatableContents)levelOne.getFirst().getContents()).getArgs()[1].equals("1"),"zero-based amplifier retains real level-I bonus");
    }
    private void contextual(MinecraftServer server){
        for(var event:NexusContextualAbilities.EVENTS){
            var carrier=(event.contains("riptide")?Items.TRIDENT:Items.DIAMOND_CHESTPLATE).getDefaultInstance();
            check(NexusAbilityTriggers.compatible(event,carrier),"contextual trigger restored: "+event);
            var seen=new HashSet<Kind>();
            for(int i=0;i<128;i++){
                var ability=NexusContextualAbilities.generate(event,carrier,RandomSource.create(i*7919L+17),i%10);
                check(ability.trigger().equals(event)&&ability.conditions().equals(Conditions.ALWAYS),"no unrelated rare conditions: "+event+"/"+i);
                for(var effect:ability.effects()){
                    check(effect.action().parameters().power()>=NexusRelicPolicy.minimumPower(effect.action()),"contextual bonus preserves useful power: "+event+"/"+i);
                    check(NexusContextualAbilities.kinds(event,carrier).contains(effect.action().kind())&&effect.target().mode()==Target.SELF
                            &&effect.position().mode()==Position.SELF_FEET,"context-specific useful self benefit: "+event+"/"+i);
                    seen.add(effect.action().kind());
                }
                if(i==0)validate(NexusRelicLore.describe(carrier,ability));
            }
            check(seen.containsAll(NexusContextualAbilities.kinds(event,carrier)),"all curated alternatives reachable: "+event);
        }
        var level=server.overworld();var spawn=level.getRespawnData().pos();level.getChunk(spawn.getX()>>4,spawn.getZ()>>4);
        var player=ProbeActors.create(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GV2Context"));
        player.setPos(spawn.getX()+.5,spawn.getY()+3,spawn.getZ()+.5);
        try{
            var relic=Items.DIAMOND_CHESTPLATE.getDefaultInstance();var self=new PositionSpec(Position.SELF_FEET,0,0,0,0);var target=new TargetSpec(Target.SELF,Filter.PLAYER);
            var freeze=new NexusAbility("tick_powder_snow",Conditions.ALWAYS,List.of(new Effect(self,target,new ActionSpec(Kind.CLEAR_FREEZE,Identifier.withDefaultNamespace("stone"),new Parameters(1,1,0,1)))),20);
            relic.set(Content.NEXUS_ABILITY,freeze);player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,relic);player.setTicksFrozen(130);player.isInPowderSnow=true;
            NexusAbilityTriggers.timers(player);check(player.getTicksFrozen()==0,"powder snow timer really clears freezing before damage threshold");player.isInPowderSnow=false;
            var respawn=new NexusAbility("respawn",Conditions.ALWAYS,List.of(new Effect(self,target,new ActionSpec(Kind.SHIELD,Identifier.withDefaultNamespace("stone"),new Parameters(0,200,0,1)))),20);
            relic.set(Content.NEXUS_ABILITY,respawn);
            var output=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());player.saveWithoutId(output);
            var saved=output.buildResult();
            player.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),saved));
            NexusAbilityTriggers.fire("respawn",player,null,player.position(),null);
            NexusAbilityRuntime.fire("respawn",player,null,player.position(),player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST));
            check(!player.hasEffect(net.minecraft.world.effect.MobEffects.RESISTANCE),"saved respawn relic cannot activate through equipment or explicit dispatch");
            var disabled=NexusRelicLore.describe(relic,respawn);validate(disabled);
            check(disabled.size()==1&&render(disabled.getFirst(),russian).contains("отключён"),"saved respawn relic tooltip reports disabled trigger");
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,ItemStack.EMPTY);
            var breaking=Items.DIAMOND_PICKAXE.getDefaultInstance();
            breaking.set(Content.NEXUS_ABILITY,new NexusAbility("item_break",Conditions.ALWAYS,List.of(new Effect(self,target,new ActionSpec(Kind.SHIELD,Identifier.withDefaultNamespace("stone"),new Parameters(0,200,0,1)))),20));
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,breaking);
            breaking.hurtAndBreak(breaking.getMaxDamage(),player,net.minecraft.world.entity.EquipmentSlot.MAINHAND);
            check(breaking.isEmpty()&&player.hasEffect(net.minecraft.world.effect.MobEffects.RESISTANCE),"native tool break destroys item and really grants protection");
            player.removeEffect(net.minecraft.world.effect.MobEffects.RESISTANCE);
            for(var event:List.of("anvil","repair","smithing","enchant")){
                var tool=Items.DIAMOND_PICKAXE.getDefaultInstance();
                tool.set(Content.NEXUS_ABILITY,new NexusAbility(event,Conditions.ALWAYS,List.of(new Effect(self,target,new ActionSpec(Kind.XP,Identifier.withDefaultNamespace("stone"),new Parameters(7,1,0,1)))),20));
                player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,tool);int before=player.totalExperience;
                NexusAbilityTriggers.operation(event,player,Items.IRON_INGOT.getDefaultInstance());
                check(player.totalExperience==before+7,"workstation event applies XP from held relic: "+event);
                NexusAbilityTriggers.operation(event,player,tool);
                check(player.totalExperience==before+7,"workstation gear/result callbacks share cooldown: "+event);
            }
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,ItemStack.EMPTY);
        }finally{player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,ItemStack.EMPTY);player.discard();}
    }
    private static Identifier id(Kind kind){return Identifier.withDefaultNamespace(switch(kind){case MOB_EFFECT,CLEAR_EFFECT->"resistance";case ATTRIBUTE,ATTR_ADD,ATTR_MULTIPLY_TOTAL->"attack_damage";case ENTITY->"zombie";case PROJECTILE->"arrow";case FILL_LIQUID->"water";case SOUND->"block.stone.break";default->"stone";});}
    private void compactLayout(){
        var selfPoint=new Effect(new PositionSpec(Position.ABOVE,0,0,0,12),new TargetSpec(Target.SELF,Filter.PLAYER),new ActionSpec(Kind.LIGHTNING,id(Kind.LIGHTNING),new Parameters(1,1,0,1)));
        var spatial=NexusRelicLore.describe(Items.STICK.getDefaultInstance(),new NexusAbility("attack_entity",Conditions.ALWAYS,List.of(selfPoint),20));validate(spatial);
        check(spatial.stream().anyMatch(row->key(row).equals(NexusRelicLore.PREFIX+"position.above")),"spatial actions retain their actual position even with a self recipient");
        var healFirst=new Effect(selfPoint.position(),selfPoint.target(),new ActionSpec(Kind.HEAL,id(Kind.HEAL),new Parameters(2,1,0,1)));
        var mixed=NexusRelicLore.describe(Items.STICK.getDefaultInstance(),new NexusAbility("attack_entity",Conditions.ALWAYS,List.of(healFirst,selfPoint),20));validate(mixed);
        check(mixed.stream().filter(row->key(row).equals(NexusRelicLore.PREFIX+"target.self")).count()==1&&mixed.stream().anyMatch(row->key(row).equals(NexusRelicLore.PREFIX+"position.above")),"shared context preserves the destination of later spatial effects without repeating the recipient");
        var target=new TargetSpec(Target.NEAREST,Filter.HOSTILE);
        var effect=new Effect(new PositionSpec(Position.SELF_FEET,0,0,0,18),target,new ActionSpec(Kind.DAMAGE,id(Kind.DAMAGE),new Parameters(6,200,0,1)));
        var rows=NexusRelicLore.describe(Items.STICK.getDefaultInstance(),new NexusAbility("attack_entity",Conditions.ALWAYS,List.of(effect),20));validate(rows);
        check(rows.stream().anyMatch(row->key(row).equals(NexusRelicLore.PREFIX+"target.range.self")),"local search folds selection, filter, radius and origin into one line");
        check(rows.stream().noneMatch(row->key(row).equals(NexusRelicLore.PREFIX+"search_radius")||key(row).equals(NexusRelicLore.PREFIX+"position.self_feet")),"local search contains no duplicate position/radius lines");
        var shifted=new Effect(new PositionSpec(Position.LOCAL_OFFSET,0,-1.5,0,12),new TargetSpec(Target.BLOCK,Filter.ANY),new ActionSpec(Kind.FALLING_BLOCK,id(Kind.FALLING_BLOCK),new Parameters(0,200,0,1)));
        rows=NexusRelicLore.describe(Items.STICK.getDefaultInstance(),new NexusAbility("use_air",Conditions.ALWAYS,List.of(shifted),20));validate(rows);
        String text=String.join("\n",rows.stream().map(row->render(row,russian)).toList());
        check(text.contains("вниз 1.5")&&!text.contains("вправо 0")&&!text.contains("скорость 0"),"offsets use actual directions without zero axes or zero falling-block velocity");
        check(rows.stream().noneMatch(row->key(row).equals(NexusRelicLore.PREFIX+"target.block")),"block action omits redundant technical target sentence");
        for(var kind:List.of(Kind.ATTRIBUTE,Kind.ATTR_ADD,Kind.ATTR_MULTIPLY_TOTAL)){
            var buff=new ActionSpec(kind,id(kind),new Parameters(.25,200,0,1));var detail=NexusRelicLore.action(buff);validate(detail);
            check(detail.size()==2&&key(detail.getFirst()).endsWith(".timed"),"temporary attribute includes strength and duration together: "+kind);
            check(key(detail.get(1)).endsWith(kind==Kind.ATTRIBUTE?"attribute.rule":"attribute.refresh"),"temporary attribute reports its real refresh behavior: "+kind);
        }
        check(russian.get(NexusRelicLore.PREFIX+"trigger").equals("%s:"),"trigger heading has no redundant label");
    }
    private void redesignedLayout(MinecraftServer server){
        var action=new ActionSpec(Kind.BREAK_BLOCK,Identifier.withDefaultNamespace("stone"),new Parameters(1,1,0,1));
        var effect=new Effect(new PositionSpec(Position.HIT_POINT,-.3437,0,-.04293,12),new TargetSpec(Target.BLOCK,Filter.ANY),action);
        var ability=new NexusAbility("drop",new Conditions(.9917,.1011,1,0,Flag.ANY),List.of(effect),1);
        var rows=NexusRelicLore.describe(Items.AMETHYST_SHARD.getDefaultInstance(),ability);validate(rows);
        check(key(rows.getFirst()).equals(NexusRelicLore.PREFIX+"trigger")&&color(rows.getFirst())==0xFFFF3A,"trigger heading is first and exactlyFFFF3A");
        check(key(rows.get(1)).equals(NexusRelicLore.PREFIX+"break_block")&&color(rows.get(1))==0x55FF55
                &&render(rows.get(1),russian).startsWith("  \u25cf "),"green effect follows trigger with indented large bullet");
        int chance=-1,cooldown=-1;
        for(int i=2;i<rows.size();i++){
            check(color(rows.get(i))==0xAAAAAA&&render(rows.get(i),russian).startsWith("  "),"all ability conditions and spatial details are indented gray");
            if(key(rows.get(i)).equals(NexusRelicLore.PREFIX+"chance"))chance=i;
            if(key(rows.get(i)).equals(NexusRelicLore.PREFIX+"cooldown"))cooldown=i;
        }
        check(chance>=0&&cooldown>chance,"chance and cooldown occupy separate ordered rows");
        check(rows.stream().anyMatch(row->key(row).equals(NexusRelicLore.PREFIX+"health.minimum")),"open-ended health range uses concise minimum health requirement");
        check(rows.stream().noneMatch(row->key(row).equals(NexusRelicLore.PREFIX+"scope.used"))
                &&rows.stream().anyMatch(row->key(row).equals(NexusRelicLore.PREFIX+"anchor.self")),"drop explains origin at player feet without vague carrier/event phrasing");
        for(var event:List.of("use_air","use_block","attack_entity","hurt_projectile","projectile_hit_block","kill_entity")){
            var located=NexusRelicLore.describe(Items.STICK.getDefaultInstance(),new NexusAbility(event,Conditions.ALWAYS,List.of(effect),20));validate(located);
            check(located.stream().anyMatch(row->key(row).startsWith(NexusRelicLore.PREFIX+"anchor.")),"saved hit-point origin names the real action context: "+event);
        }
        double[] values={0,.999,1,1.999,2,3.999,4,7.999,8,15.999,16,64,64.001};
        int[] colors={0xAAAAAA,0xAAAAAA,0xFFFFFF,0xFFFFFF,0x55FF55,0x55FF55,0x5555FF,0x5555FF,0xAA00AA,0xAA00AA,0xFFAA00,0xFFAA00,0xFF5555};
        for(int i=0;i<values.length;i++){
            var relic=Items.AMETHYST_SHARD.getDefaultInstance();relic.set(Content.NEXUS_ABILITY,ability);
            NexusArtifacts.applyArtifact(relic,new NexusArtifacts.Stats(0,0,0,0,NexusArtifactQuality.utilityFromQuality(values[i])));
            var seeded=(TranslatableContents)relic.get(DataComponents.LORE).lines().get(1).getContents();
            check(seeded.getArgs()[0]instanceof Component number&&color(number)==colors[i],
                    "quality header uses exact requested threshold color before actual-bonus reappraisal: "+values[i]);
            var copy=relic.copy();NexusArtifacts.refreshClientLore(relic,copy,server);
            var lore=copy.get(DataComponents.LORE).lines();validate(lore);
            check(color(copy.getHoverName())==0xFFAA00,"relic name is gold at quality "+values[i]);
            check(key(lore.getFirst()).equals("item.govnoshevanie2.nexus_artifact.mark")&&color(lore.getFirst())==0xAAAAAA,"gray relic label leads the tooltip");
            var quality=(TranslatableContents)lore.get(1).getContents();
            int expectedColor=color(Component.empty().withStyle(NexusArtifacts.qualityColor(NexusArtifacts.effectiveQuality(relic,server))));
            check(quality.getKey().equals("item.govnoshevanie2.nexus_artifact.quality")&&quality.getArgs()[0]instanceof Component number
                    &&color(number)==expectedColor,
                    "wire quality color follows actual bonuses instead of stale stored quality: "+values[i]);
            var before=copy.get(DataComponents.LORE);NexusArtifacts.refreshClientLore(relic,copy,server);
            check(before.equals(copy.get(DataComponents.LORE)),"formatted relic header/body remains idempotent at quality "+values[i]);
        }
        examples.add(Map.of("redesigned_relic",rows.stream().map(line->render(line,russian)).toList()));
    }
    private static int color(Component text){return text.getStyle().getColor()==null?-1:text.getStyle().getColor().getValue();}
    private static Effect effect(Kind kind,Identifier id){if(kind==Kind.ACTIVE_ACTION)id=NexusActiveActionCatalog.all().getFirst().id();
        return new Effect(new PositionSpec(Position.LOCAL_OFFSET,.25,-1.5,2,16.5),new TargetSpec(kind.block()?Target.BLOCK:kind.point()?Target.POINT:Target.NEAREST,Filter.LIVING),new ActionSpec(kind,id,new Parameters(6.03,83,12.5,3)));}
    private Map<String,String> language(String language)throws Exception{try(var input=getClass().getClassLoader().getResourceAsStream("assets/govnoshevanie2/lang/"+language+".json")){if(input==null)throw new AssertionError("missing language");var object=JsonParser.parseString(new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();var map=new HashMap<String,String>();object.entrySet().forEach(e->map.put(e.getKey(),e.getValue().getAsString()));return map;}}
    private void validate(List<Component> rows){if(rows.size()>256)throw new AssertionError("native lore limit exceeded");for(var row:rows){for(var lang:List.of(english,russian)){String result=render(row,lang);if((key(row).startsWith(NexusRelicLore.PREFIX)||key(row).startsWith(NexusEnchantmentLore.PREFIX))&&result.contains("§")||Pattern.compile("%(?:\\d+\\$)?s").matcher(result).find())throw new AssertionError("unexpanded lore "+result);longest=Math.max(longest,result.replaceAll("§[0-9A-FK-ORa-fk-or]","").length());}if(row.getStyle().isItalic())throw new AssertionError("italic lore");rendered++;}}
    private String render(Component text,Map<String,String> lang){String result;
        if(text.getContents()instanceof TranslatableContents tr){String k=tr.getKey();if((k.startsWith("item.govnoshevanie2.")||k.startsWith("artifact."))&&!lang.containsKey(k))throw new AssertionError("missing translation "+k);
            String pattern=lang.getOrDefault(k,net.minecraft.locale.Language.getInstance().getOrDefault(k));var args=tr.getArgs();var matcher=Pattern.compile("%%|%(?:(\\d+)\\$)?s").matcher(pattern);var out=new StringBuffer();int index=0;
            while(matcher.find()){String replacement;if(matcher.group().equals("%%"))replacement="%";else{int i=matcher.group(1)==null?index++:Integer.parseInt(matcher.group(1))-1;if(i>=args.length)throw new AssertionError("missing arg "+k);replacement=args[i]instanceof Component c?render(c,lang):String.valueOf(args[i]);}matcher.appendReplacement(out,Matcher.quoteReplacement(replacement));}matcher.appendTail(out);result=out.toString();
        }else{var plain=new StringBuilder();text.getContents().visit(piece->{plain.append(piece);return Optional.empty();});result=plain.toString();}
        for(var sibling:text.getSiblings())result+=render(sibling,lang);return result;
    }
    private static String key(Component row){return NexusRelicLore.key(row);}
    private String plain(ItemStack stack,Map<String,String> lang){return String.join("\n",stack.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines().stream().map(row->render(row,lang)).toList());}
    private void check(boolean passed,String detail){if(!passed)throw new AssertionError(detail);checks.add(detail);}
}
