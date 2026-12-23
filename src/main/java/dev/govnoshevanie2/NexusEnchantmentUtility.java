package dev.govnoshevanie2;

import com.google.gson.*;
import java.util.*;

/** Estimates usefulness from serialized native enchantment effects at a requested level. */
final class NexusEnchantmentUtility {
    static double loreValue(JsonElement value,int level){return lbv(value,Math.max(1,level),0);}
    static double loreChance(JsonElement value,int level){return chance(value,Math.max(1,level),0);}
    private static final int MAX_DEPTH=24;
    private NexusEnchantmentUtility() {}

    record Leveled(JsonObject definition,int level) {}

    /** Permanent native bonuses retain their practical strength instead of being log-compressed. */
    static double practical(List<Leveled> definitions,java.util.function.Function<String,NexusEnchantmentEffect> programs){
        var all=components(definitions);
        double result=defense(definitions,programs);
        if(all.containsKey("attributes"))result=finitePositive(result+attributes(all.get("attributes"),1,0,true));
        if(all.containsKey("repair_with_xp"))result=finitePositive(result+scoreComponent("repair_with_xp",all.get("repair_with_xp"),1,0));
        return result;
    }

    /** Protective HP stay meaningful at large levels instead of entering the logarithmic rarity budget. */
    static double defense(List<Leveled> definitions,java.util.function.Function<String,NexusEnchantmentEffect> programs){
        var all=components(definitions);
        double protection=all.containsKey("damage_protection")?Math.clamp(evaluateEffectEntries(all.get("damage_protection"),0,1,0),0,20)/25:0;
        double immunity=all.containsKey("damage_immunity")?entriesChance(all.get("damage_immunity"),1,0):0;
        double residual=(1-protection)*(1-immunity);
        double result=residual<=0?Double.MAX_VALUE:finitePositive(20/residual-20);
        for(var definition:definitions){
            if(!definition.definition().has("effects"))continue;
            for(var component:definition.definition().getAsJsonObject("effects").entrySet()){
                String key=component.getKey().replace("minecraft:","");
                if(!Set.of("tick","location_changed","post_attack","post_piercing_attack","hit_entity","hit_block","projectile_spawned").contains(key))continue;
                result=Math.max(result,defenseEffect(component.getValue(),definition.level(),1,20,true,programs,0));
            }
        }
        return finitePositive(result);
    }
    private static double defenseEffect(JsonElement value,int level,double probability,double period,boolean owner,
            java.util.function.Function<String,NexusEnchantmentEffect> programs,int depth){
        if(value==null||depth>MAX_DEPTH)return 0;
        if(value.isJsonArray()){double result=0;for(var child:value.getAsJsonArray())result=Math.max(result,defenseEffect(child,level,probability,period,owner,programs,depth+1));return result;}
        if(!value.isJsonObject())return 0;
        var object=value.getAsJsonObject();
        if(object.has("effect")){
            boolean self=!object.has("affected")||str(object,"affected").equals(str(object,"enchanted"));
            double chance=probability*chance(object.get("requirements"),level,0);
            return defenseEffect(object.get("effect"),level,chance,period/Math.max(1e-12,cadence(object.get("requirements"))),owner&&self,programs,depth+1);
        }
        String type=str(object,"type").replace("minecraft:","");
        if(type.equals("all_of"))return defenseEffect(object.get("effects"),level,probability,period,owner,programs,depth+1);
        if(type.equals("run_function"))return probability<=0?0:NexusRelicAppraisal.programDefense(programs.apply(str(object,"function")),level,1,period/probability);
        if(!owner||probability<=0||!type.equals("apply_mob_effect")||!object.has("to_apply"))return 0;
        var choices=object.get("to_apply");int count=choices.isJsonArray()?choices.getAsJsonArray().size():1;
        boolean absorption=choices.isJsonArray()?java.util.stream.StreamSupport.stream(choices.getAsJsonArray().spliterator(),false)
                .anyMatch(id->id.getAsString().equals("minecraft:absorption")):choices.getAsString().equals("minecraft:absorption");
        boolean resistance=choices.isJsonArray()?java.util.stream.StreamSupport.stream(choices.getAsJsonArray().spliterator(),false)
                .anyMatch(id->id.getAsString().equals("minecraft:resistance")):choices.getAsString().equals("minecraft:resistance");
        boolean regeneration=choices.isJsonArray()?java.util.stream.StreamSupport.stream(choices.getAsJsonArray().spliterator(),false)
                .anyMatch(id->id.getAsString().equals("minecraft:regeneration")):choices.getAsString().equals("minecraft:regeneration");
        if((!absorption&&!resistance&&!regeneration)||count==0)return 0;
        double amplifier=(loreValue(object.get("min_amplifier"),level)+loreValue(object.get("max_amplifier"),level))/2;
        double seconds=(loreValue(object.get("min_duration"),level)+loreValue(object.get("max_duration"),level))/2;
        double result=absorption?NexusRelicAppraisal.absorptionQuality(4*(1+Math.min(Integer.MAX_VALUE,Math.max(0,amplifier))),seconds*20,period*count/probability):0;
        if(resistance||regeneration){
            double window=Math.max(0,seconds*20/Math.max(1,period)),p=Math.clamp(probability/count,0,1);
            double whole=Math.floor(window),fraction=window-whole;
            double coverage=1-Math.pow(1-p,whole)*(1-fraction*p);
            result=Math.max(result,resistance?NexusRelicAppraisal.resistanceQuality(amplifier,coverage):NexusRelicAppraisal.regenerationQuality(amplifier,coverage));
        }
        return result;
    }

    static double score(JsonObject definition,int level) {
        return definition==null||level<1?0:score(List.of(new Leveled(definition,level)));
    }

    /** Evaluate a carrier's effects together: SET and native caps must not be added twice. */
    static double score(List<Leveled> definitions) {
        var components=components(definitions);
        double result=0;
        for(var entry:components.entrySet())result+=scoreComponent(entry.getKey(),entry.getValue(),1,0);
        // Damage, extra arrows and shorter charge time increase one another's throughput.
        double damage=components.containsKey("damage")?Math.max(0,evaluateEffectEntries(components.get("damage"),8,1,0)/8-1):0;
        double arrows=components.containsKey("projectile_count")?Math.max(0,Math.floor(evaluateEffectEntries(components.get("projectile_count"),1,1,0))-1):0;
        double rate=components.containsKey("crossbow_charge_time")?Math.max(0,1.25/Math.max(.05,evaluateEffectEntries(components.get("crossbow_charge_time"),1.25,1,0))-1):0;
        result+=damage*arrows+damage*rate+arrows*rate+damage*arrows*rate;
        return finitePositive(result);
    }

    /** Practical offense floor in extra baseline attacks, independent of the rarity budget.
     * Arrow enchantments modify the native base-damage coefficient (2), before velocity,
     * rather than an eight-HP melee hit. Velocity cancels in this relative comparison.
     */
    static double offense(List<Leveled> definitions,double baseDamage,boolean projectile,boolean crossbow) {
        var components=components(definitions);
        double damage=components.containsKey("damage")?evaluateEffectEntries(components.get("damage"),baseDamage,1,0)/baseDamage:1;
        double arrows=projectile&&components.containsKey("projectile_count")?Math.max(1,Math.floor(evaluateEffectEntries(components.get("projectile_count"),1,1,0))):1;
        double rate=crossbow&&components.containsKey("crossbow_charge_time")?1.25/Math.max(.05,evaluateEffectEntries(components.get("crossbow_charge_time"),1.25,1,0)):1;
        return finitePositive((damage*arrows*rate-1)*(projectile?1:baseDamage));
    }

    private static Map<String,JsonArray> components(List<Leveled> definitions) {
        var components=new LinkedHashMap<String,JsonArray>();
        for(var definition:definitions){
            if(definition.level()<1||!definition.definition().has("effects"))continue;
            var effects=definition.definition().getAsJsonObject("effects");
            for(var entry:effects.entrySet()){
                String component=entry.getKey().substring(entry.getKey().lastIndexOf(':')+1);
                var values=components.computeIfAbsent(component,k->new JsonArray());
                var value=atLevel(entry.getValue(),definition.level(),0);
                if(value.isJsonArray())for(var child:value.getAsJsonArray())values.add(child);
                else values.add(NexusJson.object("effect",value));
            }
        }
        return components;
    }

    private static JsonElement atLevel(JsonElement e,int level,int depth){
        if(e==null||e.isJsonNull()||depth>MAX_DEPTH)return JsonNull.INSTANCE;
        if(e.isJsonArray()){var a=new JsonArray();for(var v:e.getAsJsonArray())a.add(atLevel(v,level,depth+1));return a;}
        if(!e.isJsonObject())return e;
        var object=e.getAsJsonObject();String type=str(object,"type").replace("minecraft:","");
        if(Set.of("linear","clamped","fraction","levels_squared","exponent","lookup").contains(type))return new JsonPrimitive(finite(lbv(e,level,depth)));
        var result=new JsonObject();for(var entry:object.entrySet())result.add(entry.getKey(),atLevel(entry.getValue(),level,depth+1));return result;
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

    /** Reference scenarios: 8 HP hit, 3-block smash, 20 s fishing wait, 25-tick charge. */
    private static double scoreComponent(String c,JsonElement value,int level,int depth){
        if(depth>MAX_DEPTH)return 0;
        if(c.equals("attributes"))return attributes(value,level,depth);
        if(c.equals("damage_immunity"))return 5*entriesChance(value,level,depth);
        if(c.equals("tick"))return tickEffects(value,level,depth);
        if(Set.of("projectile_spawned","post_attack","hit_block","hit_entity","post_piercing_attack","location_changed").contains(c))
            return entityEffectList(value,level,depth);
        double base=switch(c){case "damage"->8;case "projectile_count","ammo_use","item_damage","armor_effectiveness"->1;case "repair_with_xp"->2;case "crossbow_charge_time"->1.25;case "projectile_spread"->10;default->0;};
        double result=evaluateEffectEntries(value,base,level,depth);
        return finitePositive(switch(c){
            case "damage"->(result-base)/4;
            case "smash_damage_per_fallen_block"->result*3/4;
            case "damage_protection"->Math.min(20,result)/4; // EPF stops at 80% reduction.
            case "knockback"->result/.5;
            case "projectile_count"->Math.max(0,Math.floor(result)-1); // Native integral count.
            case "projectile_piercing"->Math.floor(result)*.5;
            case "trident_return_acceleration"->Math.floor(result)*.25;
            case "mining"->result;
            case "block_experience","mob_experience"->result/4;
            case "fishing_luck_bonus"->Math.floor(result)/2;
            case "fishing_time_reduction"->Math.min(20,result)/5; // No negative waiting time.
            case "crossbow_charge_time"->Math.max(0,1.25/Math.max(.05,result)-1); // One-tick charge floor.
            case "projectile_spread"->(base-Math.max(0,result))/base;
            case "ammo_use","item_damage"->(base-Math.max(0,result))*2;
            case "armor_effectiveness"->(base-Math.max(0,result))*2.4; // Reference opponent absorbs 60%.
            case "repair_with_xp"->(result-base)/2;
            case "trident_spin_attack_strength"->result/2;
            case "equipment_drops"->Math.min(1,result)*2;
            default->0;
        });
    }

    private static double entriesChance(JsonElement e,int l,int d){if(!e.isJsonArray())return 1;double p=0;for(JsonElement x:e.getAsJsonArray())p=1-(1-p)*(1-chance(x.isJsonObject()?x.getAsJsonObject().get("requirements"):null,l,d));return p;}
    private static double evaluateEffectEntries(JsonElement e,double base,int l,int d){if(!e.isJsonArray())return valueEffect(e,base,l,d);double n=base;for(JsonElement x:e.getAsJsonArray())if(x.isJsonObject()){JsonObject o=x.getAsJsonObject();double p=o.has("requirements")?chance(o.get("requirements"),l,d+1):1;double out=valueEffect(o.get("effect"),n,l,d+1);n+=(out-n)*p;}return Math.max(0,n);}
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
    private static double chance(JsonElement e,int level,int depth){if(depth>MAX_DEPTH||e==null)return 1;if(e.isJsonPrimitive()&&e.getAsJsonPrimitive().isNumber())return clamp(e.getAsDouble());if(!e.isJsonObject())return 1;JsonObject o=e.getAsJsonObject();String t=str(o,"type");if(t.endsWith("entity_properties")&&o.has("predicate")&&o.get("predicate").isJsonObject()&&o.getAsJsonObject("predicate").size()==1&&o.getAsJsonObject("predicate").has("minecraft:periodic_tick"))return 1;if(t.endsWith("random_chance"))return chance(o.get("chance"),level,depth+1);if(t.endsWith("random_chance_with_enchanted_bonus"))return clamp(lbv(o.get("unenchanted_chance"),level,depth+1)+Math.max(0,level-1)*lbv(o.get("enchanted_chance"),level,depth+1));if(t.endsWith("all_of")){double p=1;JsonElement a=o.get("terms");if(a!=null&&a.isJsonArray())for(JsonElement x:a.getAsJsonArray())p*=chance(x,level,depth+1);return p;}if(t.endsWith("any_of")){double q=1;JsonElement a=o.get("terms");if(a!=null&&a.isJsonArray())for(JsonElement x:a.getAsJsonArray())q*=1-chance(x,level,depth+1);return 1-q;}if(t.endsWith("inverted"))return 1-chance(o.get("term"),level,depth+1);if(t.endsWith("enchantment_level"))return clamp(lbv(o.get("amount"),level,depth+1));return .5;}
    private static double entityEffectList(JsonElement e,int l,int d){if(!e.isJsonArray())return 0;double s=0;for(JsonElement x:e.getAsJsonArray())if(x.isJsonObject()){JsonObject o=x.getAsJsonObject();s+=entityEffect(o.has("effect")?o.get("effect"):x,l,d+1)*(o.has("requirements")?chance(o.get("requirements"),l,d+1):1)*cadence(o.get("requirements"));}return s;}
    private static double entityEffect(JsonElement e,int l,int d){if(d>MAX_DEPTH||e==null||!e.isJsonObject())return 0;JsonObject o=e.getAsJsonObject();String t=str(o,"type");switch(t){case "minecraft:damage_entity":return Math.max(0,(lbv(o.get("min_damage"),l,d+1)+lbv(o.get("max_damage"),l,d+1))/2)/4;case "minecraft:ignite":return Math.max(0,lbv(o.get("duration"),l,d+1))/5;case "minecraft:apply_impulse":return Math.max(0,lbv(o.get("magnitude"),l,d+1));case "minecraft:apply_mob_effect":return mobEffect(o,l,d+1);case "minecraft:attribute":return attributes(NexusJson.array(o),l,d+1);case "minecraft:all_of":return entityEffectList(o.get("effects"),l,d+1);default:return 0;}}
    private record Buff(double value,double uptime) {}
    private static double tickEffects(JsonElement entries,int level,int depth){
        if(!entries.isJsonArray())return 0;
        var buffs=new HashMap<String,List<Buff>>();double other=0;
        for(var e:entries.getAsJsonArray())if(e.isJsonObject()){
            var entry=e.getAsJsonObject();var effect=entry.getAsJsonObject("effect");
            if(effect==null)continue;
            if(!str(effect,"type").equals("minecraft:apply_mob_effect")){
                other+=entityEffect(effect,level,depth+1)*chance(entry.get("requirements"),level,depth+1)*cadence(entry.get("requirements"));continue;
            }
            var choices=effect.get("to_apply");if(choices==null||!choices.isJsonArray()||choices.getAsJsonArray().isEmpty())continue;
            double duration=Math.max(0,(lbv(effect.get("min_duration"),level,depth+1)+lbv(effect.get("max_duration"),level,depth+1))/2);
            double p=chance(entry.get("requirements"),level,depth+1)/choices.getAsJsonArray().size();
            double draws=Math.max(0,duration*cadence(entry.get("requirements")));
            double whole=Math.floor(draws),fraction=draws-whole;
            double missed=whole==0?1:Math.pow(1-Math.min(1,p),whole);
            double uptime=1-missed*(1-fraction*p);
            for(var choice:choices.getAsJsonArray()){
                var single=effect.deepCopy();single.add("to_apply",NexusJson.array(choice));single.addProperty("min_duration",10);single.addProperty("max_duration",10);
                buffs.computeIfAbsent(choice.getAsString(),k->new ArrayList<>()).add(new Buff(mobEffect(single,level,depth+1),uptime));
            }
        }
        // Same status does not add its amplifier to itself. Independent procs can improve uptime.
        for(var values:buffs.values()){
            values.sort(Comparator.comparingDouble(Buff::value).reversed());double absent=1;
            for(var buff:values){other+=absent*buff.uptime()*buff.value();absent*=1-buff.uptime();}
        }
        return finitePositive(other);
    }

    private static double mobEffect(JsonObject o,int level,int depth){
        double amplifier=Math.max(0,(lbv(o.get("min_amplifier"),level,depth)+lbv(o.get("max_amplifier"),level,depth))/2);
        double duration=Math.max(0,(lbv(o.get("min_duration"),level,depth)+lbv(o.get("max_duration"),level,depth))/2);
        var choices=o.get("to_apply");if(choices==null||!choices.isJsonArray()||choices.getAsJsonArray().isEmpty())return 0;
        double total=0;
        for(var choice:choices.getAsJsonArray()){
            String effect=choice.getAsString().replace("minecraft:","");
            // Value over a ten-second reference encounter; reapplication refreshes duration.
            double uptime=Math.min(1,duration/10);
            total+=switch(effect){
                case "speed","haste"->(amplifier+1)*uptime;
                case "regeneration"->NexusAbilityMetrics.potion(net.minecraft.resources.Identifier.withDefaultNamespace(effect),amplifier)*Math.min(10,duration);
                case "resistance"->Math.min(1,.2*(amplifier+1))*5*uptime;
                case "strength"->3*(amplifier+1)/4*uptime;
                case "health_boost","absorption"->(amplifier+1)*uptime;
                case "instant_health"->Math.min(20,Math.scalb(4.0,(int)Math.min(Integer.MAX_VALUE,amplifier)))/4;
                case "instant_damage"->Math.min(Float.MAX_VALUE,Math.scalb(6.0,(int)Math.min(Integer.MAX_VALUE,amplifier)))/4;
                case "fire_resistance","water_breathing","slow_falling","night_vision","invisibility"->uptime;
                default->0; // Unknown/cosmetic effects are not an assumed bonus.
            };
        }
        return total/choices.getAsJsonArray().size();
    }

    static double attributeScore(JsonElement entries){return attributes(entries,1,0,true);}
    private static double attributes(JsonElement e,int l,int d){
        return attributes(e,l,d,false);
    }
    private static double attributes(JsonElement e,int l,int d,boolean practical){
        if(!e.isJsonArray())return 0;
        var nativeModifiers=new LinkedHashMap<String,JsonObject>();int unnamed=0;
        for(var x:e.getAsJsonArray())if(x.isJsonObject()){
            var o=x.getAsJsonObject();String attribute=str(o,"attribute");
            // Native modifier IDs replace earlier entries on the same attribute/slot.
            nativeModifiers.put(attribute+"/"+(o.has("id")?str(o,"id"):"#"+unnamed++),o);
        }
        var amounts=new LinkedHashMap<String,double[]>();
        for(var o:nativeModifiers.values()){
            String attr=str(o,"attribute");
            double a=lbv(o.get("amount"),l,d+1);var parts=amounts.computeIfAbsent(attr,k->new double[]{0,0,1});
            switch(str(o,"operation")){
                case "add_multiplied_base"->parts[1]+=a;
                case "add_multiplied_total"->parts[2]*=1+a;
                default->parts[0]+=a;
            }
        }
        double sum=0;
        for(var entry:amounts.entrySet()){
            String attr=entry.getKey().substring(entry.getKey().indexOf(':')+1);var parts=entry.getValue();
            double base=switch(attr){case "movement_speed"->.1;case "max_health"->20;case "attack_damage"->8;case "attack_speed"->4;case "armor"->15;case "armor_toughness"->4;case "knockback_resistance","explosion_knockback_resistance","attack_knockback","max_absorption","luck","sweeping_damage_ratio","oxygen_bonus","mining_efficiency","water_movement_efficiency","movement_efficiency"->0;case "submerged_mining_speed"->.2;case "sneaking_speed"->.3;case "step_height"->.6;case "safe_fall_distance"->3;case "gravity"->.08;case "jump_strength"->.42;case "block_interaction_range"->4.5;case "entity_interaction_range"->3;default->1;};
            if(practical)base=NexusAbilityMetrics.practicalAttributeBase(net.minecraft.resources.Identifier.parse(entry.getKey()));
            double after=finite((base+parts[0])*(1+parts[1])*parts[2]);
            double delta=after-base;
            if(practical){sum+=NexusAbilityMetrics.practicalAttribute(net.minecraft.resources.Identifier.parse(entry.getKey()),base,after);continue;}
            sum+=switch(attr){
                case "movement_speed"->Math.max(0,delta)/.02;
                case "max_health","attack_damage"->Math.max(0,delta)/4;
                case "attack_speed"->Math.max(0,delta)/.4;
                case "attack_knockback"->Math.max(0,delta)/.5;
                case "max_absorption"->Math.max(0,delta)/4;
                case "jump_strength"->Math.max(0,delta)/.1;
                case "armor"->Math.max(0,Math.min(30,after)-base)/3;
                case "armor_toughness"->Math.max(0,Math.min(20,after)-base)/4;
                case "knockback_resistance","explosion_knockback_resistance"->clamp(after)*2;
                case "water_movement_efficiency","movement_efficiency","sweeping_damage_ratio","submerged_mining_speed","sneaking_speed"->Math.max(0,Math.clamp(after,0,1)-base)/.2;
                case "fall_damage_multiplier","burning_time"->Math.max(0,base-Math.max(0,after))*2;
                case "gravity","scale","camera_distance","waypoint_transmit_range","waypoint_receive_range"->0;
                default->Math.max(0,delta);
            };
        }
        return finitePositive(sum);
    }
    private static double finitePositive(double d){return Math.max(0,finite(d));}private static double finite(double d){return Double.isNaN(d)?0:Math.max(-Double.MAX_VALUE,Math.min(Double.MAX_VALUE,d));}private static double clamp(double d){return Math.max(0,Math.min(1,finite(d)));}private static String str(JsonObject o,String k){return o.has(k)?o.get(k).getAsString():"";}private static double num(JsonObject o,String k,double d){return o.has(k)&&o.get(k).isJsonPrimitive()?finite(o.get(k).getAsDouble()):d;}
}
