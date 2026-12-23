package dev.govnoshevanie2;

import com.google.gson.*;

/** One-time, ID-preserving rebalance of known shipped revision-three defenses. */
final class NexusEnchantmentBalance {
    private NexusEnchantmentBalance() {}
    static JsonObject restore(JsonObject saved){
        var result=saved.deepCopy();
        if(!saved.has("artifact_generator")||saved.get("artifact_generator").getAsInt()!=3||saved.has("artifact_balance"))return result;
        var value=result.getAsJsonObject("value");if(value==null||!value.has("effects"))return result;
        var effects=value.getAsJsonObject("effects");
        if(effects.has("minecraft:damage_protection"))for(var entry:effects.getAsJsonArray("minecraft:damage_protection")){
            var o=entry.getAsJsonObject();if(o.has("requirements"))continue;
            var original=NexusEnchantmentNormalization.affine(o.get("effect"),1);if(original==null)continue;
            double base=Math.max(.1,original.apply(0)*.35);
            o.add("effect",NexusJson.object("type","minecraft:add","value",NexusJson.object("type","minecraft:linear","base",base,"per_level_above_first",base)));
        }
        if(effects.has("minecraft:damage_immunity"))for(var entry:effects.getAsJsonArray("minecraft:damage_immunity")){
            var requirement=entry.getAsJsonObject().getAsJsonObject("requirements");
            if(requirement==null||!requirement.has("chance")||!requirement.get("chance").isJsonObject())continue;
            var chance=requirement.getAsJsonObject("chance");if(!chance.has("amount")||!chance.get("amount").isJsonObject())continue;
            var fraction=chance.getAsJsonObject("amount");if(!fraction.has("numerator")||!fraction.get("numerator").isJsonObject()||!fraction.has("denominator"))continue;
            var numerator=fraction.getAsJsonObject("numerator");if(!numerator.has("base"))continue;
            double budget=numerator.get("base").getAsDouble();
            fraction.add("denominator",NexusJson.object("type","minecraft:linear","base",200+budget,"per_level_above_first",budget));
        }
        result.addProperty("artifact_balance",1);return result;
    }
}
