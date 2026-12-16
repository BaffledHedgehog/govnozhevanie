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
        catalogueCoverage(server,checks);
        var profile=NexusProfile.create(9131,0x4e585155414c4954L,9131,0);
        var compiled=NexusCompiler.compile(server,profile,null);
        var registry=compiled.access().lookupOrThrow(Registries.ENCHANTMENT);
        int generated=0,providers=0;boolean ownName=false;var components=new HashSet<String>();
        for(var e:compiled.definitions()){
            var d=e.getAsJsonObject();String type=d.get("registry").getAsString();
            if(type.equals("minecraft:enchantment")){
                generated++;require(d.get("artifact_generator").getAsInt()==2,"definition is still a vanilla clone");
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
        double low=-1,high=-1;
        for(double unit:new double[]{.1,.5,.9,.99,.9999}){
            var drop=NexusArtifacts.rollLoot(item.copy(),server,1,unit,0);
            double q=NexusArtifacts.storedQuality(drop);
            require(Double.isFinite(q)&&q>=0&&drop.getCount()==1&&drop.getMaxStackSize()==1,"invalid rolled artifact");
            if(low<0)low=q;high=q;
            var before=drop.get(DataComponents.ENCHANTMENTS);NexusArtifacts.refreshLegacy(drop,server);
            require(Math.abs(q-NexusArtifacts.storedQuality(drop))<1e-8&&before.equals(drop.get(DataComponents.ENCHANTMENTS)),"refresh changed quality/effects");
        }
        require(high>low+1,"actual loot strengths do not respond to quality tail");
        var shallow=NexusArtifacts.rollLoot(item.copy(),server,1,.5,0);
        var deep=NexusArtifacts.rollLoot(item.copy(),server,20,.5,0);
        require(NexusArtifacts.storedQuality(deep)>NexusArtifacts.storedQuality(shallow),"depth does not improve actual artifact strength");
        checks.add("per-item tail changes native enchantment levels; depth20 exceeds depth1; refresh preserves actual fractional quality");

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

        // Simulate an actual old catalogue on unused IDs. Existing effects must survive upgrade.
        var legacyProfile=NexusProfile.create(9132,profile.seed(),9132,0);
        String oldPrefix=profile.key("").toString(),newPrefix=legacyProfile.key("").toString();
        var legacy=JsonParser.parseString(compiled.definitions().toString().replace(oldPrefix,newPrefix)).getAsJsonArray();
        var oldValues=new HashMap<String,JsonElement>();
        for(var e:legacy){var d=e.getAsJsonObject();if(d.get("registry").getAsString().equals("minecraft:enchantment")){
            d.remove("artifact_generator");oldValues.put(d.get("id").getAsString(),d.get("value").deepCopy());
        }}
        var migrated=NexusCompiler.compile(server,legacyProfile,legacy);
        int fresh=0,retained=0;
        for(var e:migrated.definitions()){
            var d=e.getAsJsonObject();String id=d.get("id").getAsString();
            if(oldValues.containsKey(id)){require(d.get("value").equals(oldValues.get(id)),"old item effect changed in migration");retained++;}
            if(d.has("artifact_generator")&&d.get("artifact_generator").getAsInt()==2)fresh++;
        }
        require(retained==oldValues.size()&&fresh>=5,"legacy catalogue upgrade lost old effects or new definitions");
        require(NexusSpecialMobs.rewriteEntityLootDefinitions(legacyProfile,migrated.definitions())>=0,"entity loot migration failed");
        checks.add("old enchantment IDs/effects retained; v2 catalogue appended before registry sealing and saved native loot remains decodable");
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
                definitions++;var effects=d.getAsJsonObject("value").getAsJsonObject("effects");components.addAll(effects.keySet());collectTypes(effects,types);
            }
        }
        var wanted=Set.of("damage_protection","damage_immunity","damage","smash_damage_per_fallen_block","knockback","armor_effectiveness","post_attack","post_piercing_attack","hit_block","item_damage","equipment_drops","location_changed","tick","ammo_use","projectile_piercing","projectile_spawned","projectile_spread","projectile_count","trident_return_acceleration","fishing_time_reduction","fishing_luck_bonus","block_experience","mob_experience","repair_with_xp","attributes","crossbow_charge_time","crossbow_charging_sounds","trident_sound","prevent_equipment_drop","prevent_armor_change","trident_spin_attack_strength");
        var missing=new HashSet<String>();for(var name:wanted)if(!components.contains("minecraft:"+name))missing.add(name);
        require(missing.isEmpty(),"native generator component families unreachable: "+missing);
        for(var type:Set.of("add","multiply","set","remove_binomial","all_of","exponential","linear","clamped","fraction","levels_squared","exponent","lookup"))require(types.contains("minecraft:"+type),"native formula never generated: "+type);
        checks.add("96 unpublished native-codec catalogues cover all31 components, six value effects and seven level-value forms: "+definitions+" generated enchantments");
    }
    private static void collectTypes(JsonElement e,Set<String> types){
        if(e.isJsonArray())for(var child:e.getAsJsonArray())collectTypes(child,types);
        else if(e.isJsonObject())for(var child:e.getAsJsonObject().entrySet()){
            if(child.getKey().equals("type")&&child.getValue().isJsonPrimitive())types.add(child.getValue().getAsString());collectTypes(child.getValue(),types);
        }
    }
    private static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
