package dev.govnoshevanie2;

import com.google.gson.*;
import java.util.Set;

/** Read-only lore projection. Published native effects, order and random rolls stay intact. */
final class NexusEnchantmentNormalization {
    private NexusEnchantmentNormalization() {}
    private static final Set<String> SCALARS=Set.of("damage","smash_damage_per_fallen_block","damage_protection","knockback","projectile_piercing","projectile_count","block_experience","fishing_luck_bonus","fishing_time_reduction","mob_experience","trident_return_acceleration","trident_spin_attack_strength","crossbow_charge_time","projectile_spread","armor_effectiveness","repair_with_xp");
    record Affine(double factor,double offset) {
        double apply(double input){return input*factor+offset;}
        Affine then(Affine next){return new Affine(factor*next.factor,offset*next.factor+next.offset);}
    }
    static JsonElement project(String component,JsonElement value,int level){
        if(!SCALARS.contains(component))return value;
        if(!value.isJsonArray()){
            var affine=affine(effect(value),level);
            return affine==null?value:replace(value,affine);
        }
        var source=value.getAsJsonArray();var result=new JsonArray();
        for(int i=0;i<source.size();){
            var first=source.get(i);var combined=affine(effect(first),level);
            if(combined==null){result.add(first);i++;continue;}
            var context=context(first);int end=i+1;
            // Never move operations across a different condition: A,B,A is not A+A,B.
            // Separate entries also perform separate random requirement rolls.
            // Keep even identical conditional entries separate rather than imply one shared roll.
            while(!context.has("requirements")&&end<source.size()&&context.equals(context(source.get(end)))){
                var next=affine(effect(source.get(end)),level);if(next==null)break;
                var candidate=combined.then(next);
                if(!Double.isFinite(candidate.factor)||!Double.isFinite(candidate.offset))break;
                combined=candidate;end++;
            }
            result.add(replace(first,combined));i=end;
        }
        return result;
    }
    private static JsonElement effect(JsonElement entry){return entry.isJsonObject()&&entry.getAsJsonObject().has("effect")?entry.getAsJsonObject().get("effect"):entry;}
    private static JsonObject context(JsonElement entry){
        if(!entry.isJsonObject())return new JsonObject();var o=entry.getAsJsonObject().deepCopy();
        if(o.has("effect"))o.remove("effect");else o=new JsonObject();return o;
    }
    private static JsonElement replace(JsonElement entry,Affine value){
        JsonObject effect;
        if(value.factor==0)effect=NexusJson.object("type","minecraft:set","value",value.offset);
        else if(value.factor==1)effect=NexusJson.object("type","minecraft:add","value",value.offset);
        else if(value.offset==0)effect=NexusJson.object("type","minecraft:multiply","factor",value.factor);
        else effect=NexusJson.object("type","govnoshevanie2:affine_lore","factor",value.factor,"offset",value.offset);
        if(entry.isJsonObject()&&entry.getAsJsonObject().has("effect")){var copy=entry.getAsJsonObject().deepCopy();copy.add("effect",effect);return copy;}
        return effect;
    }
    static Affine affine(JsonElement value,int level){
        if(value==null)return null;
        if(value.isJsonArray()){
            var result=new Affine(1,0);for(var e:value.getAsJsonArray()){var part=affine(e,level);if(part==null)return null;result=result.then(part);}
            return Double.isFinite(result.factor)&&Double.isFinite(result.offset)?result:null;
        }
        if(!value.isJsonObject())return null;var o=value.getAsJsonObject();if(!o.has("type"))return null;
        var type=o.get("type").getAsString().replace("minecraft:","");
        Affine result=switch(type){
            case "add"->new Affine(1,NexusEnchantmentUtility.loreValue(o.get("value"),level));
            case "multiply"->new Affine(NexusEnchantmentUtility.loreValue(o.get("factor"),level),0);
            case "set"->new Affine(0,NexusEnchantmentUtility.loreValue(o.get("value"),level));
            case "exponential"->new Affine(Math.pow(NexusEnchantmentUtility.loreValue(o.get("base"),level),NexusEnchantmentUtility.loreValue(o.get("exponent"),level)),0);
            case "all_of"->affine(o.get("effects"),level);
            default->null;
        };
        return result!=null&&Double.isFinite(result.factor)&&Double.isFinite(result.offset)?result:null;
    }

    /** Passive attribute-array entries share activation; event-based attributes are not passed here. */
    static JsonArray attributes(JsonElement value,int level){
        if(!value.isJsonArray())return NexusJson.array(value);
        var groups=new java.util.LinkedHashMap<String,java.util.List<JsonObject>>();
        for(var element:value.getAsJsonArray()){
            if(!element.isJsonObject())continue;var o=element.getAsJsonObject();
            groups.computeIfAbsent(o.has("attribute")?o.get("attribute").getAsString():"",ignored->new java.util.ArrayList<>()).add(o);
        }
        var result=new JsonArray();
        for(var group:groups.entrySet()){
            var ids=new java.util.LinkedHashMap<String,JsonObject>();boolean missing=false;
            for(var entry:group.getValue()){if(!entry.has("id")){missing=true;break;}ids.put(entry.get("id").getAsString(),entry);}
            if(missing){group.getValue().forEach(result::add);continue;}
            double add=0,base=0,total=1;boolean known=true;
            for(var entry:ids.values()){
                double amount=NexusEnchantmentUtility.loreValue(entry.get("amount"),level);
                switch(entry.has("operation")?entry.get("operation").getAsString():"add_value"){
                    case "add_value"->add+=amount;
                    case "add_multiplied_base"->base+=amount;
                    case "add_multiplied_total"->total*=1+amount;
                    default->known=false;
                }
            }
            if(!known||!Double.isFinite(add)||!Double.isFinite(base)||!Double.isFinite(total)){group.getValue().forEach(result::add);continue;}
            int operations=(add!=0?1:0)+(base!=0?1:0)+(total!=1?1:0);
            var copy=group.getValue().getFirst().deepCopy();
            if(operations<=1){copy.addProperty("operation",add!=0?"add_value":base!=0?"add_multiplied_base":"add_multiplied_total");copy.addProperty("amount",add!=0?add:base!=0?base:total-1);}
            else{copy.addProperty("gv2_combined",true);copy.addProperty("gv2_add",add);copy.addProperty("gv2_base",base);copy.addProperty("gv2_total",total-1);}
            result.add(copy);
        }
        return result;
    }
}
