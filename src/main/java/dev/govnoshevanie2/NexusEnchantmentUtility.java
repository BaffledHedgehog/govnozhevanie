package dev.govnoshevanie2;

import com.google.gson.*;
import java.util.Locale;

/** Estimates usefulness from serialized native enchantment effects at a requested level. */
final class NexusEnchantmentUtility {
    private static final int MAX_DEPTH=24;
    private NexusEnchantmentUtility() {}

    static double score(JsonObject enchantmentDefinition,int level) {
        if(enchantmentDefinition==null||level<1)return 0;
        JsonElement effects=enchantmentDefinition.get("effects");
        return effects==null?0:finitePositive(scoreComponents(effects,level,0));
    }

    static double programScore(JsonElement e,int level,java.util.function.ToDoubleFunction<String> utility){
        if(e==null||e.isJsonNull())return 0;
        if(e.isJsonArray()){double sum=0;for(var child:e.getAsJsonArray())sum+=programScore(child,level,utility);return finitePositive(sum);}
        if(!e.isJsonObject())return 0;
        var object=e.getAsJsonObject();
        if(object.has("effect"))return programScore(object.get("effect"),level,utility)
                *chance(object.get("requirements"),level,0)*cadence(object.get("requirements"));
        if(str(object,"type").equals("minecraft:run_function")&&object.has("function"))return utility.applyAsDouble(object.get("function").getAsString());
        double sum=0;for(var entry:object.entrySet())if(!entry.getKey().equals("requirements"))sum+=programScore(entry.getValue(),level,utility);
        return finitePositive(sum);
    }
    private static double cadence(JsonElement e){
        if(e==null)return 1;
        if(e.isJsonArray()){double result=1;for(var child:e.getAsJsonArray())result*=cadence(child);return result;}
        if(!e.isJsonObject())return 1;
        var object=e.getAsJsonObject();
        if(object.has("minecraft:periodic_tick")&&object.get("minecraft:periodic_tick").isJsonPrimitive())return 20.0/Math.max(1,object.get("minecraft:periodic_tick").getAsInt());
        double result=1;for(var entry:object.entrySet())result*=cadence(entry.getValue());return result;
    }

    private static double scoreComponents(JsonElement e,int level,int depth) {
        if(depth>MAX_DEPTH||e==null||e.isJsonNull())return 0;
        if(e.isJsonArray()){double s=0;for(JsonElement v:e.getAsJsonArray())s+=scoreComponents(v,level,depth+1);return s;}
        if(!e.isJsonObject())return 0;
        JsonObject o=e.getAsJsonObject();double s=0;
        for(var entry:o.entrySet()) {
            String k=entry.getKey().toLowerCase(Locale.ROOT); JsonElement v=entry.getValue();
            String component=k.substring(k.lastIndexOf(':')+1);

            switch(component){
                case "damage","smash_damage_per_fallen_block","damage_protection","knockback","projectile_piercing","projectile_count","projectile_spawned","post_attack","hit_block","hit_entity","post_piercing_attack","tick","location_changed","mining","block_experience","fishing_luck_bonus","fishing_time_reduction","mob_experience","trident_return_acceleration","trident_spin_attack_strength","crossbow_charge_time","projectile_spread","armor_effectiveness","ammo_use","item_damage","repair_with_xp","damage_immunity","equipment_drops","prevent_equipment_drop","prevent_armor_change","attributes":
                    s+=scoreComponent(component,v,level,depth+1);continue;
                default: continue;
            }
        }
        return s;
    }

    private static double scoreComponent(String c,JsonElement value,int level,int depth){
        if(depth>MAX_DEPTH)return 0;
        if(c.equals("prevent_equipment_drop")||c.equals("prevent_armor_change"))return 0;
        if(c.equals("damage_immunity"))return 5*entriesChance(value,level,depth);
        if(c.equals("attributes"))return attributes(value,level,depth);
        double base=0,div=1;boolean reduce=false;
        switch(c){
            case "damage","smash_damage_per_fallen_block","knockback","projectile_piercing","projectile_count","trident_return_acceleration","mining","block_experience","fishing_luck_bonus","mob_experience": div=4;break;
            case "damage_protection": div=2;break;
            case "projectile_spawned","post_attack","hit_block","hit_entity","post_piercing_attack","tick","location_changed": return entityEffectList(value,level,depth);
            case "fishing_time_reduction": div=4;break;
            case "crossbow_charge_time": base=10;reduce=true;return Math.max(0,base-valueEffect(value,base,level,depth))/4;
            case "projectile_spread": base=10;reduce=true;break;
            case "item_damage","ammo_use": base=1;reduce=true;break;
            case "armor_effectiveness": base=1;reduce=true;break;
            case "repair_with_xp": base=1;break;
            case "trident_spin_attack_strength":return Math.max(0,valueEffect(value,0,level,depth));
            case "equipment_drops": return positiveValue(value,level,depth)*2;
            default:return 0;
        }
        return Math.max(0,reduce?base-evaluateEffectEntries(value,base,level,depth):evaluateEffectEntries(value,base,level,depth)-base)/div;
    }

    private static double entriesChance(JsonElement e,int l,int d){if(!e.isJsonArray())return 1;double p=0;for(JsonElement x:e.getAsJsonArray())p=Math.min(1,p+chance(x.isJsonObject()?x.getAsJsonObject().get("requirements"):null,l,d));return p;}
    private static double evaluateEffectEntries(JsonElement e,double base,int l,int d){if(!e.isJsonArray())return 0;double n=base;for(JsonElement x:e.getAsJsonArray())if(x.isJsonObject()){JsonObject o=x.getAsJsonObject();double p=o.has("requirements")?chance(o.get("requirements"),l,d+1):1;double out=valueEffect(o.get("effect"),n,l,d+1);n+=(out-n)*p;}return Math.max(0,n);}
    private static double positiveValue(JsonElement e,int l,int d){return evaluateEffectEntries(e,0,l,d);}
    private static double valueEffect(JsonElement e,double input,int level,int depth){
        if(depth>MAX_DEPTH||e==null)return input;
        if(e.isJsonArray()){double x=input;for(JsonElement v:e.getAsJsonArray())x=valueEffect(v,x,level,depth+1);return x;}
        if(!e.isJsonObject())return input;
        JsonObject o=e.getAsJsonObject();String t=str(o,"type");double val;
        switch(t){
            case "minecraft:add","add":return input+lbv(o.get("value"),level,depth+1);
            case "minecraft:multiply","multiply":return input*lbv(o.get("factor"),level,depth+1);
            case "minecraft:set","set":return lbv(o.get("value"),level,depth+1);
            case "minecraft:remove_binomial","remove_binomial":return input*(1-chance(o.get("chance"),level,depth+1));
            case "minecraft:all_of","all_of":return valueEffect(o.get("effects"),input,level,depth+1);
            case "minecraft:exponential","exponential":return input*Math.pow(Math.max(0,lbv(o.get("base"),level,depth+1)),lbv(o.get("exponent"),level,depth+1));
            default:return input;
        }
    }
    private static double lbv(JsonElement e,int level,int depth){
        if(depth>MAX_DEPTH||e==null)return 0;if(e.isJsonPrimitive()&&e.getAsJsonPrimitive().isNumber())return finite(e.getAsDouble());if(!e.isJsonObject())return 0;
        JsonObject o=e.getAsJsonObject();String t=str(o,"type");double base;
        switch(t){case "minecraft:linear","linear":return num(o,"base",0)+num(o,"per_level_above_first",0)*(level-1);
            case "minecraft:clamped","clamped":return Math.max(num(o,"min",-Double.MAX_VALUE),Math.min(num(o,"max",Double.MAX_VALUE),lbv(o.get("value"),level,depth+1)));
            case "minecraft:fraction","fraction":double den=lbv(o.get("denominator"),level,depth+1);return den==0?0:lbv(o.get("numerator"),level,depth+1)/den;
            case "minecraft:levels_squared","levels_squared":return (double)level*level+num(o,"added",0);
            case "minecraft:exponent","exponent":return Math.pow(Math.max(0,lbv(o.get("base"),level,depth+1)),o.has("power")?lbv(o.get("power"),level,depth+1):1);
            case "minecraft:lookup","lookup":JsonElement a=o.get("values");if(a!=null&&a.isJsonArray()&&level<=a.getAsJsonArray().size())return lbv(a.getAsJsonArray().get(level-1),level,depth+1);return lbv(o.get("fallback"),level,depth+1);
            default:return 0;}
    }
    private static double chance(JsonElement e,int level,int depth){if(depth>MAX_DEPTH||e==null)return 1;if(e.isJsonPrimitive()&&e.getAsJsonPrimitive().isNumber())return clamp(e.getAsDouble());if(!e.isJsonObject())return 1;JsonObject o=e.getAsJsonObject();String t=str(o,"type");if(t.endsWith("random_chance"))return chance(o.get("chance"),level,depth+1);if(t.endsWith("random_chance_with_enchanted_bonus"))return clamp(lbv(o.get("unenchanted_chance"),level,depth+1)+Math.max(0,level-1)*lbv(o.get("enchanted_chance"),level,depth+1));if(t.endsWith("all_of")){double p=1;JsonElement a=o.get("terms");if(a!=null&&a.isJsonArray())for(JsonElement x:a.getAsJsonArray())p*=chance(x,level,depth+1);return p;}if(t.endsWith("any_of")){double q=1;JsonElement a=o.get("terms");if(a!=null&&a.isJsonArray())for(JsonElement x:a.getAsJsonArray())q*=1-chance(x,level,depth+1);return 1-q;}if(t.endsWith("inverted"))return 1-chance(o.get("term"),level,depth+1);if(t.endsWith("enchantment_level"))return clamp(lbv(o.get("amount"),level,depth+1));return .5;}
    private static double entityEffectList(JsonElement e,int l,int d){if(!e.isJsonArray())return 0;double s=0;for(JsonElement x:e.getAsJsonArray())if(x.isJsonObject()){JsonObject o=x.getAsJsonObject();s+=entityEffect(o.has("effect")?o.get("effect"):x,l,d+1)*(o.has("requirements")?chance(o.get("requirements"),l,d+1):1);}return s;}
    private static double entityEffect(JsonElement e,int l,int d){if(d>MAX_DEPTH||e==null||!e.isJsonObject())return 0;JsonObject o=e.getAsJsonObject();String t=str(o,"type");switch(t){case "minecraft:damage_entity":return Math.max(0,(lbv(o.get("min_damage"),l,d+1)+lbv(o.get("max_damage"),l,d+1))/2)/4;case "minecraft:ignite":return Math.max(0,lbv(o.get("duration"),l,d+1))/5;case "minecraft:apply_impulse":return Math.max(0,lbv(o.get("magnitude"),l,d+1));case "minecraft:apply_mob_effect":return Math.max(0,(lbv(o.get("min_amplifier"),l,d+1)+lbv(o.get("max_amplifier"),l,d+1))/2+1)*Math.max(0,(lbv(o.get("min_duration"),l,d+1)+lbv(o.get("max_duration"),l,d+1))/2)/10;case "minecraft:attribute":return attributes(NexusJson.array(o),l,d+1);case "minecraft:all_of":return entityEffectList(o.get("effects"),l,d+1);default:return 0;}}
    private static double attributes(JsonElement e,int l,int d){if(!e.isJsonArray())return 0;double s=0;for(JsonElement x:e.getAsJsonArray())if(x.isJsonObject()){JsonObject o=x.getAsJsonObject();double a=lbv(o.get("amount"),l,d+1);if(a<=0)continue;String attr=str(o,"attribute");double unit=attr.endsWith("movement_speed")?.02:attr.endsWith("max_health")||attr.endsWith("attack_damage")?4:attr.endsWith("attack_speed")?.4:attr.endsWith("armor")?3:1;s+=a/unit;}return s;}
    private static double finitePositive(double d){return Math.max(0,finite(d));}private static double finite(double d){return Double.isNaN(d)?0:Math.max(-Double.MAX_VALUE,Math.min(Double.MAX_VALUE,d));}private static double clamp(double d){return Math.max(0,Math.min(1,finite(d)));}private static String str(JsonObject o,String k){return o.has(k)?o.get(k).getAsString():"";}private static double num(JsonObject o,String k,double d){return o.has(k)&&o.get(k).isJsonPrimitive()?finite(o.get(k).getAsDouble()):d;}
}
