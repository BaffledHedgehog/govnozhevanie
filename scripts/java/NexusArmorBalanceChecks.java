package dev.govnoshevanie2;

import com.google.gson.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.damagesource.CombatRules;

/** Native caps and unpublished-codec catalogues; no chunk generation or retained registries. */
final class NexusArmorBalanceChecks {
    static void run(MinecraftServer server,List<String> checks){
        near(CombatRules.getDamageAfterMagicAbsorb(100,20),20);
        near(CombatRules.getDamageAfterMagicAbsorb(100,10000),20);
        var protection=NexusJson.object("effects",NexusJson.object("minecraft:damage_protection",NexusJson.array(NexusJson.object("effect",NexusJson.object("type","minecraft:add","value",20)))));
        var immune=NexusJson.object("effects",NexusJson.object("minecraft:damage_immunity",NexusJson.array(NexusJson.object("effect",NexusJson.object(),"requirements",NexusJson.object("type","minecraft:random_chance","chance",.5)))));
        var low=new NexusEnchantmentUtility.Leveled(protection,1);
        near(NexusEnchantmentUtility.defense(List.of(low),id->null),80);
        near(NexusEnchantmentUtility.defense(List.of(new NexusEnchantmentUtility.Leveled(immune,1)),id->null),20);
        near(NexusEnchantmentUtility.defense(List.of(low,new NexusEnchantmentUtility.Leveled(immune,1)),id->null),180);
        var saved=NexusJson.object("id","govnoshevanie2:nexus/test/enchantment/0","registry","minecraft:enchantment","artifact_generator",3,"value",protection.deepCopy());
        var balanced=NexusEnchantmentBalance.restore(saved);
        require(saved.getAsJsonObject("value").equals(protection)&&balanced.get("id").equals(saved.get("id")),"defense restore changed source or ID");
        require(NexusEnchantmentBalance.restore(balanced).equals(balanced),"defense balance migration repeated");
        var corrected=balanced.getAsJsonObject("value").getAsJsonObject("effects").getAsJsonArray("minecraft:damage_protection").get(0).getAsJsonObject().get("effect");
        near(NexusEnchantmentNormalization.affine(corrected,1).apply(0),7);
        var armorAttributes=new HashSet<String>();var weaponAttributes=new HashSet<String>();int armor=0,armorWithoutProtection=0;
        for(int i=0;i<128;i++){
            var profile=NexusProfile.create(975000+i,0x554e495645525341L+i*977L,975000+i,0);
            var compiler=new NexusCompiler(server,profile);var ids=new ArrayList<String>();
            NexusEnchantmentGenerator.generate(compiler,profile,ids);compiler.sealEnchantments();
            for(var published:compiler.definitionView()){
                var entry=published.getAsJsonObject();if(!entry.has("artifact_category"))continue;
                var definition=entry.getAsJsonObject("value");var effects=definition.getAsJsonObject("effects");
                boolean isArmor=entry.get("artifact_category").getAsString().equals("armor");
                if(isArmor){armor++;if(!effects.has("minecraft:damage_protection"))armorWithoutProtection++;
                    for(String invalid:List.of("minecraft:trident_spin_attack_strength","minecraft:trident_return_acceleration","minecraft:projectile_count","minecraft:smash_damage_per_fallen_block"))require(!effects.has(invalid),"item-specific weapon effect on armor");
                }
                double first=NexusArtifacts.forEnchantment(compiler.definitionView(),entry.get("id").getAsString(),1).usefulness();
                require(first>0&&Double.isFinite(first),"universal enchantment has no cost/value");
                if(effects.has("minecraft:attributes"))for(var attribute:effects.getAsJsonArray("minecraft:attributes")){
                    String name=attribute.getAsJsonObject().get("attribute").getAsString().replace("minecraft:","");
                    if(isArmor)armorAttributes.add(name);else weaponAttributes.add(name);
                    var single=NexusJson.object("effects",NexusJson.object("minecraft:attributes",NexusJson.array(attribute.deepCopy())));
                    require(NexusEnchantmentUtility.score(single,1)>0,"universal attribute unpriced: "+name);
                    require(NexusEnchantmentUtility.score(single,2)>NexusEnchantmentUtility.score(single,1),"universal attribute does not increase cost by level: "+name);
                }
                if(effects.has("minecraft:damage_immunity")){
                    var requirement=effects.getAsJsonArray("minecraft:damage_immunity").get(0).getAsJsonObject().get("requirements");
                    require(NexusEnchantmentUtility.loreChance(requirement,4)<.03,"ordinary generated immunity still excessive");
                }
                if(effects.has("minecraft:damage_protection")){
                    var effect=effects.getAsJsonArray("minecraft:damage_protection").get(0).getAsJsonObject().get("effect");
                    require(NexusEnchantmentNormalization.affine(effect,4).apply(0)<3.6,"ordinary protection budget excessive");
                }
            }
        }
        require(armorWithoutProtection>armor/4,"armor still forced to protection");
        require(armorAttributes.containsAll(NexusEnchantmentRules.universalAttributes()),"armor universal attributes missing: "+armorAttributes);
        require(weaponAttributes.containsAll(NexusEnchantmentRules.universalAttributes()),"weapon universal attributes missing: "+weaponAttributes);
        checks.add("128 native-codec catalogues: all24 universal attributes work and carry cost in armor/weapons; protection not mandatory, ordinary immunity below3%; native80% EPF cap and effective-HP price floors");
    }
    private static void near(double actual,double expected){require(Math.abs(actual-expected)<1e-4,"native defense mismatch "+actual+" != "+expected);}
    private static void require(boolean good,String message){if(!good)throw new AssertionError(message);}
}
