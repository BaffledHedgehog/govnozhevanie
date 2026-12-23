package dev.govnoshevanie2;

import com.google.gson.*;
import java.util.*;

/** Deterministic reference scenarios for native artifact appraisal. */
public final class NexusEnchantmentMetricChecks {
    private NexusEnchantmentMetricChecks() {}
    public static void run(List<String> checks){
        var damage=definition("damage",entries(effect("add","value",4)));
        var protection=definition("damage_protection",entries(effect("add","value",20)));
        equal(score(damage),1,"four HP damage");
        equal(score(protection),5,"EPF cap");
        equal(NexusEnchantmentUtility.score(List.of(new NexusEnchantmentUtility.Leveled(protection,1),new NexusEnchantmentUtility.Leveled(protection,1))),5,"duplicate protection saturates");
        equal(score(definition("crossbow_charge_time",effect("multiply","factor",.5))),1,"half charge time doubles rate");
        equal(score(definition("armor_effectiveness",entries(effect("multiply","factor",.5)))),1.2,"armor penetration");
        equal(score(definition("ammo_use",entries(effect("remove_binomial","chance",2)))),2,"ammo saving capped probability");
        equal(score(definition("item_damage",entries(effect("remove_binomial","chance",1)))),2,"unbreakable conservation");
        equal(score(definition("projectile_count",entries(effect("set","value",1)))),0,"one arrow is baseline");
        equal(score(definition("projectile_count",entries(effect("add","value",.9)))),0,"fractional arrow does not count");
        equal(score(definition("fishing_time_reduction",entries(effect("add","value",100)))),4,"wait cannot become negative");
        equal(score(definition("repair_with_xp",entries(effect("multiply","factor",2)))),1,"native two durability baseline");
        equal(score(attribute("movement_speed",.2,"add_multiplied_base")),1,"movement multiplied base");
        equal(score(attribute("movement_speed",.02,"add_value")),1,"movement additive");
        equal(score(attribute("fall_damage_multiplier",-.5,"add_value")),1,"lower fall multiplier helps");
        equal(score(attribute("fall_damage_multiplier",.5,"add_value")),0,"higher fall multiplier not bonus");
        equal(score(attribute("waypoint_transmit_range",100,"add_value")),0,"no arbitrary cosmetic attribute score");
        var arrows=definition("projectile_count",entries(effect("add","value",1)));
        double combined=NexusEnchantmentUtility.score(List.of(new NexusEnchantmentUtility.Leveled(damage,1),new NexusEnchantmentUtility.Leveled(arrows,1)));
        require(combined>score(damage)+score(arrows),"damage/arrow synergy missing");
        equal(score(attribute("knockback_resistance",0,"add_value")),0,"zero knockback resistance adds nothing");
        equal(score(attribute("knockback_resistance",.25,"add_value")),.5,"knockback resistance uses zero base");
        var buff=tick(20);
        equal(NexusEnchantmentUtility.score(List.of(new NexusEnchantmentUtility.Leveled(buff,1),new NexusEnchantmentUtility.Leveled(buff,1))),score(buff),"identical permanent status does not double amplifier");
        var set=definition("damage",entries(effect("set","value",8)));
        equal(NexusEnchantmentUtility.score(List.of(new NexusEnchantmentUtility.Leveled(damage,1),new NexusEnchantmentUtility.Leveled(set,1))),0,"later SET replaces bonus");
        var growing=definition("damage",entries(NexusJson.object("type","minecraft:add","value",NexusJson.object("type","minecraft:linear","base",1,"per_level_above_first",2))));
        equal(NexusEnchantmentUtility.score(growing,3),1.25,"level curves before combining");
        double rapid=score(tick(20)),slow=score(tick(200));require(rapid>slow,"periodic tick cadence ignored");
        var nativeDamage=List.of(new NexusEnchantmentUtility.Leveled(damage,1));
        equal(NexusEnchantmentUtility.offense(nativeDamage,2,true,true),2,"native arrow coefficient2 practical baseline");
        equal(NexusEnchantmentUtility.offense(nativeDamage,8,false,false),4,"native melee practical floor uses four extra HP above baseline8");
        var charge=new NexusEnchantmentUtility.Leveled(definition("crossbow_charge_time",effect("multiply","factor",.5)),1);
        var volley=List.of(nativeDamage.getFirst(),new NexusEnchantmentUtility.Leveled(arrows,1),charge);
        equal(NexusEnchantmentUtility.offense(volley,2,true,true),11,"native offense damage/volley/charge product");
        equal(NexusEnchantmentUtility.offense(volley,2,true,false),5,"crossbow charge cannot improve bow offense");
        equal(NexusEnchantmentUtility.offense(volley,8,false,false),4,"projectile-only effects cannot improve melee offense");
        equal(NexusEnchantmentUtility.offense(List.of(nativeDamage.getFirst(),new NexusEnchantmentUtility.Leveled(set,1)),2,true,true),3,"practical later SET replaces rather than adds damage");
        checks.add("native enchantment metrics: reference/cap/operation/order/cadence/synergy cases plus projectile/melee practical baselines, multiplicative offense, carrier mechanics and SET composition");
    }
    private static JsonObject tick(int period){return definition("tick",NexusJson.array(NexusJson.object("effect",NexusJson.object("type","minecraft:apply_mob_effect","to_apply",NexusJson.array("minecraft:speed"),"min_duration",2,"max_duration",2,"min_amplifier",0,"max_amplifier",0),"requirements",NexusJson.object("type","minecraft:entity_properties","predicate",NexusJson.object("minecraft:periodic_tick",period)))));}
    private static JsonObject attribute(String id,double amount,String operation){return definition("attributes",NexusJson.array(NexusJson.object("id","govnoshevanie2:test","attribute","minecraft:"+id,"amount",amount,"operation",operation)));}
    private static JsonObject effect(String type,String key,double amount){return NexusJson.object("type","minecraft:"+type,key,amount);}
    private static JsonArray entries(JsonObject effect){return NexusJson.array(NexusJson.object("effect",effect));}
    private static JsonObject definition(String component,JsonElement value){return NexusJson.object("effects",NexusJson.object("minecraft:"+component,value));}
    private static double score(JsonObject d){return NexusEnchantmentUtility.score(d,1);}
    private static void equal(double actual,double expected,String message){require(Math.abs(actual-expected)<1e-8,message+": "+actual+" != "+expected);}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
