package dev.govnoshevanie2;

import com.google.gson.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import static dev.govnoshevanie2.NexusRelicLore.n;

/** Localised descriptions of the published definition at the item's real enchantment level. */
final class NexusEnchantmentLore {
    static final String PREFIX="item.govnoshevanie2.nexus_enchant_lore.";
    private NexusEnchantmentLore() {}
    private static Component row(String key,Object... args){return Content.description(PREFIX+key,args);}
    static List<Component> describe(JsonObject definition,int level,Function<String,NexusEnchantmentEffect> programs) {
        var rows=new ArrayList<Component>();
        if(definition.has("slots")) {
            var slots=Component.empty();int count=0;
            for(var slot:definition.getAsJsonArray("slots")){if(count++>0)slots.append(", ");slots.append(Component.translatable(PREFIX+"slot."+slot.getAsString()));}
            if(count>0)rows.add(row("slot",slots));
        }
        if(!definition.has("effects"))return rows;
        for(var component:definition.getAsJsonObject("effects").entrySet()) {
            String name=component.getKey().replace("minecraft:","");
            if(name.equals("attributes")){
                for(var entry:NexusEnchantmentNormalization.attributes(component.getValue(),level))attribute(rows,entry.getAsJsonObject(),level);
                continue;
            }
            var value=NexusEnchantmentNormalization.project(name,component.getValue(),level);
            if(value.isJsonArray())for(var entry:value.getAsJsonArray())entry(rows,name,entry,level,programs);
            else entry(rows,name,value,level,programs);
        }
        return rows;
    }
    private static void entry(List<Component> rows,String component,JsonElement value,int level,Function<String,NexusEnchantmentEffect> programs) {
        if(!value.isJsonObject())return;
        var entry=value.getAsJsonObject();JsonElement effect=entry.has("effect")?entry.get("effect"):entry;
        boolean event=java.util.Set.of("tick","post_attack","post_piercing_attack","projectile_spawned","hit_block","hit_entity","location_changed").contains(component);
        if(event)rows.add(row("event",Component.translatable(PREFIX+"event."+component)));
        if(entry.has("requirements")) {
            double chance=NexusEnchantmentUtility.loreChance(entry.get("requirements"),level);
            if(chance<1)rows.add(row("chance",n(chance*100)));
            int period=period(entry.get("requirements"));if(period>0)rows.add(row("period",n(period/20.0)));
        }
        if(entry.has("enchanted")||entry.has("affected")) {
            String enchanted=str(entry,"enchanted","owner"),affected=str(entry,"affected","owner");
            rows.add(enchanted.equals(affected)?row("target.same"):row("target",Component.translatable(PREFIX+"entity."+enchanted),Component.translatable(PREFIX+"entity."+affected)));
        }
        switch(component) {
            case "attributes" -> attribute(rows,effect.getAsJsonObject(),level);
            case "damage_immunity" -> rows.add(row("immune"));
            case "tick","post_attack","post_piercing_attack","projectile_spawned","hit_block","hit_entity","location_changed" -> {
                entity(rows,effect,level,programs,component);
            }
            case "item_damage","ammo_use" -> {
                var o=effect.getAsJsonObject();rows.add(row(component,n(NexusEnchantmentUtility.loreValue(o.get("chance"),level)*100)));
            }
            default -> numeric(rows,component,effect,level);
        }
    }
    private static void numeric(List<Component> rows,String component,JsonElement effect,int level) {
        if(effect.isJsonArray()){for(var child:effect.getAsJsonArray())numeric(rows,component,child,level);return;}
        if(!effect.isJsonObject())return;var o=effect.getAsJsonObject();String type=str(o,"type","").replace("minecraft:","");
        if(type.equals("all_of")){numeric(rows,component,o.get("effects"),level);return;}
        Component label=Component.translatable(PREFIX+"component."+component);
        switch(type) {
            case "govnoshevanie2:affine_lore" -> {
                double offset=o.get("offset").getAsDouble();
                rows.add(row("affine",label,n(o.get("factor").getAsDouble()),(offset<0?"-":"+")+n(Math.abs(offset))));
            }
            case "add","set" -> rows.add(row(type,label,n(NexusEnchantmentUtility.loreValue(o.get("value"),level))));
            case "multiply" -> rows.add(row("multiply",label,n(NexusEnchantmentUtility.loreValue(o.get("factor"),level))));
            case "exponential" -> rows.add(row("multiply",label,n(Math.pow(NexusEnchantmentUtility.loreValue(o.get("base"),level),NexusEnchantmentUtility.loreValue(o.get("exponent"),level)))));
            default -> rows.add(row("unsupported",label));
        }
    }
    private static void attribute(List<Component> rows,JsonObject o,int level) {
        var id=Identifier.tryParse(str(o,"attribute","minecraft:movement_speed"));
        Component name=BuiltInRegistries.ATTRIBUTE.get(id).<Component>map(h->Component.translatable(h.value().getDescriptionId())).orElse(Component.literal(id.toString()));
        if(o.has("gv2_combined")){
            var parts=Component.empty();int count=0;
            for(var part:List.of("add","base","total")){
                double value=o.get("gv2_"+part).getAsDouble();if(value==0)continue;
                if(count++>0)parts.append("; ");
                parts.append(NexusRelicLore.row("attribute.part."+part,(value>0?"+":"")+n(value*(part.equals("add")?1:100))));
            }
            rows.add(NexusRelicLore.row("attribute.combined",name,parts));
            return;
        }
        double amount=NexusEnchantmentUtility.loreValue(o.get("amount"),level);
        if(amount==0){rows.add(NexusRelicLore.row("inactive_effect"));return;}
        String operation=str(o,"operation","add_value");
        rows.add(NexusRelicLore.row(operation.equals("add_multiplied_base")?"attribute.base":operation.equals("add_multiplied_total")?"attribute.total":"attribute.add",name,n(amount*(operation.equals("add_value")?1:100))));
    }
    private static void entity(List<Component> rows,JsonElement effect,int level,Function<String,NexusEnchantmentEffect> programs,String event) {
        if(effect==null)return;
        if(effect.isJsonArray()){for(var child:effect.getAsJsonArray())entity(rows,child,level,programs,event);return;}
        if(!effect.isJsonObject())return;var o=effect.getAsJsonObject();
        if(o.has("effect")){entry(rows,event,o,level,programs);return;}
        switch(str(o,"type","").replace("minecraft:","")) {
            case "all_of" -> {for(var child:o.getAsJsonArray("effects"))entity(rows,child,level,programs,event);}
            case "attribute" -> attribute(rows,o,level);
            case "damage_entity" -> rows.add(row("damage.compact",range(v(o,"min_damage",level),v(o,"max_damage",level))));
            case "ignite" -> rows.add(NexusRelicLore.row("fire",n(v(o,"duration",level))));
            case "apply_impulse" -> {
                rows.add(row("impulse",n(v(o,"magnitude",level))));
                if(o.has("direction")){var a=o.getAsJsonArray("direction");rows.add(row("vector",n(a.get(0).getAsDouble()),n(a.get(1).getAsDouble()),n(a.get(2).getAsDouble())));}
            }
            case "apply_mob_effect" -> {
                var effects=o.get("to_apply");
                if(effects!=null && effects.isJsonArray())for(var id:effects.getAsJsonArray())potion(rows,id.getAsString(),o,level);
                else if(effects!=null)potion(rows,effects.getAsString(),o,level);
            }
            case "run_function" -> {
                String id=str(o,"function","");var program=programs.apply(id);
                if(program!=null)rows.addAll(program(program,level));
                else rows.add(row("program_unavailable"));
            }
            default -> rows.add(row("unsupported",Component.translatable(PREFIX+"event."+event)));
        }
    }
    private static void potion(List<Component> rows,String id,JsonObject o,int level) {
        var parsed=Identifier.tryParse(id);Component name=parsed==null?Component.literal(id):BuiltInRegistries.MOB_EFFECT.get(parsed)
                .<Component>map(h->h.value().getDisplayName()).orElse(Component.literal(id));
        rows.add(row("potion.compact",name,range(v(o,"min_amplifier",level)+1,v(o,"max_amplifier",level)+1),range(v(o,"min_duration",level),v(o,"max_duration",level))));
    }
    static List<Component> program(NexusEnchantmentEffect program,int level) {
        return program(program,level,1);
    }
    static List<Component> program(NexusEnchantmentEffect program,int level,double strength) {
        var rows=new ArrayList<Component>();if(program.chance()<1)rows.add(row("program.chance",n(program.chance()*100)));
        for(var op:program.operations()) {
            double power=Math.min(Float.MAX_VALUE,op.power()*(1+.1*Math.max(0,level-1))*strength);
            String p=n(power),time=n(Math.min(Integer.MAX_VALUE,op.duration()*strength)/20.0);String kind=op.kind();
            switch(kind) {
                case "heal","second_wind" -> rows.add(row("owner_heal",p));
                case "blink" -> rows.add(row("blink",p));
                case "vortex","shove" -> rows.add(NexusRelicLore.row(kind.equals("shove")?"push":"pull",n(power*.12)));
                case "poison","slow","weakness","flash","glow","awakening","self_buff","march","totem" -> {
                    String effect=switch(kind){case "poison"->"poison";case "slow"->"slowness";case "weakness"->"weakness";case "flash"->"blindness";case "glow","awakening"->"glowing";case "totem"->"absorption";default->"speed";};
                    double amp=switch(kind){case "poison","weakness","totem","self_buff","march"->Math.floor(power/8);case "slow"->Math.floor(power/5);default->0;};
                    if(kind.equals("self_buff")||kind.equals("march")||kind.equals("totem"))rows.add(row("owner"));
                    rows.add(NexusRelicLore.row("potion",BuiltInRegistries.MOB_EFFECT.get(Identifier.withDefaultNamespace(effect)).orElseThrow().value().getDisplayName(),n(amp+1),time));
                }
                case "fire" -> rows.add(NexusRelicLore.row("fire",time));
                case "extinguish" -> rows.add(NexusRelicLore.row("extinguish"));
                case "lightning","thunder" -> rows.add(row("lightning",p));
                case "fangs","fang_arc","fang_wall" -> rows.add(row("fangs",n(Math.floor(1+power/3))));
                case "xp","xp_rain" -> rows.add(row("owner_xp",n(Math.floor(1+power))));
                case "harvest","webbreak","thaw","frostpath" -> {rows.add(NexusRelicLore.row(kind));rows.add(row("terrain"));}
                default -> rows.add(row("cosmetic"));
            }
        }
        return rows;
    }
    private static double v(JsonObject o,String key,int level){return NexusEnchantmentUtility.loreValue(o.get(key),level);}
    private static String range(double low,double high){return low==high?n(low):n(low)+"–"+n(high);}
    private static String str(JsonObject o,String key,String fallback){return o.has(key)?o.get(key).getAsString():fallback;}
    private static int period(JsonElement e){
        if(e==null)return 0;if(e.isJsonArray()){for(var v:e.getAsJsonArray()){int p=period(v);if(p>0)return p;}}
        if(e.isJsonObject()){var o=e.getAsJsonObject();if(o.has("minecraft:periodic_tick"))return o.get("minecraft:periodic_tick").getAsInt();for(var v:o.entrySet()){int p=period(v.getValue());if(p>0)return p;}}
        return 0;
    }
}
