package dev.govnoshevanie2;

import com.google.gson.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.enchantment.providers.EnchantmentProvider;
import java.util.*;
import static dev.govnoshevanie2.NexusJson.*;

/** Fresh native effect compositions. Vanilla entries supply discovery tags only. */
final class NexusEnchantmentGenerator {
    private record Equipment(String category,String items,String slot,String source,String primary) {}
    private static final Equipment[] EQUIPMENT={
        new Equipment("weapon","#minecraft:enchantable/sharp_weapon","mainhand","sharpness","damage"),
        new Equipment("weapon","#minecraft:enchantable/mace","mainhand","density","smash_damage_per_fallen_block"),
        new Equipment("weapon","#minecraft:enchantable/lunge","hand","lunge","damage"),
        new Equipment("armor","#minecraft:enchantable/head_armor","head","respiration","damage_protection"),
        new Equipment("armor","#minecraft:enchantable/chest_armor","chest","protection","damage_protection"),
        new Equipment("armor","#minecraft:enchantable/leg_armor","legs","swift_sneak","damage_protection"),
        new Equipment("armor","#minecraft:enchantable/foot_armor","feet","feather_falling","damage_protection"),
        new Equipment("tool","#minecraft:enchantable/mining","mainhand","efficiency","mining"),
        new Equipment("bow","#minecraft:enchantable/bow","hand","power","damage"),
        new Equipment("crossbow","#minecraft:enchantable/crossbow","hand","piercing","damage"),
        new Equipment("trident","#minecraft:enchantable/trident","hand","impaling","damage"),
        new Equipment("fishing","#minecraft:enchantable/fishing","hand","luck_of_the_sea","fishing_time_reduction"),
        new Equipment("odd","","hand","unbreaking","movement")
    };
    private NexusEnchantmentGenerator() {}

    static void generate(NexusCompiler c,NexusProfile p,List<String> ids) {
        generate(c,p,ids,"");
    }
    static void generate(NexusCompiler c,NexusProfile p,List<String> ids,String suffix) {
        var r=new SplittableRandom(p.seed()^0x454e4348414e54L);
        int count=heavy(r,5,5,35);
        for(int i=0;i<count;i++) {
            var equipment=EQUIPMENT[r.nextInt(EQUIPMENT.length)];
            var id=p.key("enchantment/"+suffix+i);
            // Loot rolls its own unbounded quality. These are small per-level units,
            // so a finite registry catalogue never caps artifact quality.
            double utility=r.nextDouble(.02,.08);
            double quality=NexusArtifactQuality.qualityFromUtility(utility);
            var effects=object();
            // Structural work is bounded independently of numeric quality.
            int atoms=r.nextInt(1,5);
            double remaining=utility;
            for(int n=0;n<atoms;n++) {
                double share=n==atoms-1?remaining:remaining*r.nextDouble(.35,.8);remaining-=share;
                beneficial(effects,equipment,n==0?equipment.primary():secondary(r,equipment),share,r,id,n,n==0);
            }
            nativeExtras(c,p,effects,equipment,r,i,utility,suffix);
            String items=equipment.items();
            Object supported=items.isEmpty()?array("minecraft:stick","minecraft:blaze_rod","minecraft:carrot_on_a_stick","minecraft:warped_fungus_on_a_stick","minecraft:brush"):items;
            int base=r.nextInt(1,26),step=r.nextInt(1,17),levels=255;
            var j=object("description",object("translate","enchantment.govnoshevanie2.nexus_generated.name","with",array(
                    object("translate","enchantment.govnoshevanie2.nexus_generated.prefix."+r.nextInt(16)),
                    object("translate","enchantment.govnoshevanie2.nexus_generated.suffix."+r.nextInt(16)))),
                    "supported_items",supported,"slots",array(equipment.slot()),"weight",r.nextInt(1,11),"max_level",levels,
                    "min_cost",object("base",base,"per_level_above_first",step),
                    "max_cost",object("base",base+r.nextInt(10,41),"per_level_above_first",step),
                    "anvil_cost",r.nextInt(1,9),"effects",effects);
            c.enchantment(id,j,Identifier.withDefaultNamespace(equipment.source()));
            var saved=c.definitionView().get(c.definitionView().size()-1).getAsJsonObject();
            saved.addProperty("artifact_quality",quality);saved.addProperty("artifact_utility",utility);
            saved.addProperty("artifact_category",equipment.category());saved.addProperty("artifact_generator",2);
            ids.add(id.toString());
        }
    }

    /** Providers refer to the now-sealed generated enchantment registry. */
    static void providers(NexusCompiler c,NexusProfile p,List<String> ids) {
        providers(c,p,ids,"");
    }
    static void providers(NexusCompiler c,NexusProfile p,List<String> ids,String suffix) {
        var list=new JsonArray();ids.forEach(list::add);
        c.add(Registries.ENCHANTMENT_PROVIDER,EnchantmentProvider.DIRECT_CODEC,p.key("enchantment_provider/"+suffix+"single"),
                object("type","minecraft:single","enchantment",ids.get(0),"level",1));
        c.add(Registries.ENCHANTMENT_PROVIDER,EnchantmentProvider.DIRECT_CODEC,p.key("enchantment_provider/"+suffix+"by_cost"),
                object("type","minecraft:by_cost","enchantments",list,"cost",object("type","minecraft:uniform","min_inclusive",10,"max_inclusive",50)));
        c.add(Registries.ENCHANTMENT_PROVIDER,EnchantmentProvider.DIRECT_CODEC,p.key("enchantment_provider/"+suffix+"by_cost_with_difficulty"),
                object("type","minecraft:by_cost_with_difficulty","enchantments",list,"min_cost",5,"max_cost_span",30));
    }

    private static String secondary(SplittableRandom r,Equipment e) {
        String[] pool=switch(e.category()) {
            case "armor" -> new String[]{"damage_protection","repair_with_xp","item_damage","movement","location_changed","damage_immunity"};
            case "tool" -> new String[]{"mining","block_experience","repair_with_xp","item_damage"};
            case "bow" -> new String[]{"damage","knockback","ammo_use","mob_experience","item_damage"};
            case "crossbow" -> new String[]{"damage","projectile_piercing","projectile_spread","projectile_count","crossbow_charge_time","ammo_use","item_damage"};
            case "trident" -> new String[]{"damage","trident_return_acceleration","trident_spin_attack_strength","item_damage","knockback"};
            case "fishing" -> new String[]{"fishing_luck_bonus","fishing_time_reduction","item_damage","repair_with_xp"};
            case "odd" -> new String[]{"movement","location_changed"};
            default -> new String[]{"damage","knockback","armor_effectiveness","equipment_drops","mob_experience","item_damage"};
        };
        return pool[r.nextInt(pool.length)];
    }

    private static void beneficial(JsonObject effects,Equipment equipment,String component,double budget,SplittableRandom r,Identifier id,int atom,boolean primary) {
        switch(component) {
            case "movement","mining","location_changed" -> {
                String attribute=component.equals("mining")?"block_break_speed":"movement_speed";
                var modifier=object("id",id+"/"+atom,"attribute","minecraft:"+attribute,
                        "amount",primary?growing(r,budget*.12):lbv(r,budget*.12),"operation","add_multiplied_base");
                if(component.equals("location_changed")) {
                    modifier.addProperty("type","minecraft:attribute");append(effects,component,object("effect",modifier));
                } else append(effects,"attributes",modifier);
            }
            case "damage_immunity" -> append(effects,component,object("effect",object(),"requirements",chance(budget/(5+budget))));
            case "item_damage","ammo_use" -> append(effects,component,object("effect",reduction(r,budget)));
            case "crossbow_charge_time" -> effects.add("minecraft:"+component,reduction(r,budget));
            case "projectile_spread","armor_effectiveness" -> append(effects,component,object("effect",reduction(r,budget)));
            case "trident_spin_attack_strength" -> effects.add("minecraft:"+component,add(r,budget*.5));
            default -> {
                double scale=switch(component) {
                    case "damage_protection" -> 2;
                    case "damage","smash_damage_per_fallen_block" -> 1.5;
                    case "knockback" -> .2;
                    case "projectile_piercing","projectile_count" -> .5;
                    case "fishing_time_reduction" -> .7;
                    default -> 1;
                };
                var entry=object("effect",primary?object("type","minecraft:add","value",growing(r,budget*scale)):positive(r,budget*scale));
                if(component.equals("equipment_drops")){entry.addProperty("enchanted","attacker");entry.addProperty("affected","victim");}
                append(effects,component,entry);
            }
        }
    }

    private static void nativeExtras(NexusCompiler c,NexusProfile p,JsonObject effects,Equipment e,SplittableRandom r,int index,double utility,String suffix) {
        // Flavor, costs and curses are excluded from artifact utility.
        if(r.nextInt(12)==0)effects.add("minecraft:prevent_equipment_drop",object());
        if(e.category().equals("armor")&&r.nextInt(12)==0)effects.add("minecraft:prevent_armor_change",object());
        if(e.category().equals("crossbow")&&r.nextBoolean())effects.add("minecraft:crossbow_charging_sounds",array(object(
                "start","minecraft:item.crossbow.quick_charge_"+r.nextInt(1,4),"end","minecraft:item.crossbow.loading_end")));
        if(e.category().equals("trident")&&r.nextBoolean())effects.add("minecraft:trident_sound",array("minecraft:item.trident.riptide_"+r.nextInt(1,4)));
        if(r.nextBoolean()) {
            String component=switch(e.category()) {
                case "armor","odd","fishing","tool" -> "tick";
                case "bow","crossbow" -> r.nextBoolean()?"projectile_spawned":"post_attack";
                case "trident" -> r.nextBoolean()?"hit_block":"post_attack";
                default -> e.source().equals("lunge")?"post_piercing_attack":"post_attack";
            };
            // Context-specific programs reuse the bounded Java dispatcher. Tick
            // activation uses native chance/periodic requirements, not a global scan.
            String[] kinds=switch(component) {
                case "post_attack" -> new String[]{"heal","shove","fire","poison","slow","weakness","glow","echo","shards"};
                case "tick","post_piercing_attack" -> new String[]{"heal","self_buff","extinguish","echo","rings","stars","cloud"};
                case "hit_block" -> new String[]{"harvest","webbreak","thaw","frostpath","echo","rings"};
                default -> new String[]{"echo","rings","stars","cloud","shards"};
            };
            var operations=new JsonArray();
            int count=r.nextInt(1,4);
            for(int n=0;n<count;n++)operations.add(object("kind",kinds[r.nextInt(kinds.length)],
                    "power",utility/count,"duration",r.nextInt(20,31)));
            var program=p.key("program/"+suffix+index);c.program(program,object("chance",1,"operations",operations));
            var entry=object("effect",object("type","minecraft:run_function","function",program.toString()));
            JsonObject requirement=randomRequirement(r,component);
            if(component.equals("tick"))requirement=object("type","minecraft:all_of","terms",array(requirement,
                    object("type","minecraft:entity_properties","entity","this","predicate",object("minecraft:periodic_tick",r.nextInt(40,121)))));
            entry.add("requirements",requirement);
            if(component.equals("post_attack")){entry.addProperty("enchanted","attacker");entry.addProperty("affected","victim");}
            append(effects,component,entry);
        }
    }

    /** Conditions only reference parameters present in the selected native context. */
    private static JsonObject randomRequirement(SplittableRandom r,String component) {
        var probability=chance(r.nextDouble(.1,.8));
        JsonObject other=switch(r.nextInt(4)) {
            case 0 -> object("type","minecraft:weather_check","raining",r.nextBoolean());
            case 1 -> object("type","minecraft:location_check","predicate",object("can_see_sky",r.nextBoolean()));
            case 2 -> object("type","minecraft:entity_properties","entity","this","predicate",object("minecraft:flags",object("is_on_ground",r.nextBoolean())));
            default -> chance(r.nextDouble(.4,1));
        };
        return object("type",r.nextBoolean()?"minecraft:all_of":"minecraft:any_of","terms",array(probability,other));
    }
    private static JsonObject chance(double chance){return object("type","minecraft:random_chance","chance",chance);}
    private static void append(JsonObject effects,String component,JsonObject effect) {
        String key="minecraft:"+component;
        if(!effects.has(key))effects.add(key,new JsonArray());effects.getAsJsonArray(key).add(effect);
    }
    private static JsonObject add(SplittableRandom r,double value){return object("type","minecraft:add","value",lbv(r,value));}
    private static JsonElement growing(SplittableRandom r,double value) {
        // A primary effect always grows: a finite catalogue must not turn a loot
        // quality roll into a ceiling merely by choosing a constant/clamped curve.
        if(r.nextBoolean())return object("type","minecraft:linear","base",value,"per_level_above_first",value*r.nextDouble(.1,.8));
        return object("type","minecraft:fraction","numerator",object("type","minecraft:exponent","base",
                object("type","minecraft:linear","base",1,"per_level_above_first",1),"power",2),"denominator",1/Math.max(1e-30,value));
    }
    private static JsonObject positive(SplittableRandom r,double value) {
        // Add is valid even when the native input starts at zero. Multiplication alone
        // would silently produce no protection/XP/damage bonus in those contexts.
        if(r.nextBoolean())return add(r,value);
        double factor=r.nextDouble(1.02,1.6);
        return object("type","minecraft:all_of","effects",array(add(r,value/factor),
                r.nextBoolean()?object("type","minecraft:multiply","factor",factor):
                        object("type","minecraft:exponential","base",factor,"exponent",1)));
    }
    private static JsonObject reduction(SplittableRandom r,double budget) {
        double fraction=1/(1+budget);
        var diminishing=object("type","minecraft:fraction","numerator",1,"denominator",lbv(r,1+budget));
        return switch(r.nextInt(4)) {
            case 0 -> object("type","minecraft:multiply","factor",diminishing);
            case 1 -> object("type","minecraft:exponential","base",diminishing,"exponent",1);
            case 2 -> object("type","minecraft:remove_binomial","chance",object("type","minecraft:clamped","value",lbv(r,1-fraction),"min",0,"max",1));
            default -> object("type","minecraft:all_of","effects",array(
                    object("type","minecraft:multiply","factor",fraction),
                    object("type","minecraft:set","value",diminishing)));
        };
    }

    /** All seven native LBV forms, normalized to the supplied level-one value. */
    private static JsonElement lbv(SplittableRandom r,double value) {
        double growth=r.nextDouble(.05,.5);
        var linear=object("type","minecraft:linear","base",value,"per_level_above_first",value*growth);
        return switch(r.nextInt(7)) {
            case 0 -> NexusJson.value(value);
            case 1 -> linear;
            case 2 -> object("type","minecraft:clamped","value",linear,"min",0,"max",Math.max(.000001,value*(1+growth*12)));
            case 3 -> object("type","minecraft:fraction","numerator",object("type","minecraft:linear","base",value*2,"per_level_above_first",value*growth*2),"denominator",2);
            case 4 -> object("type","minecraft:fraction","numerator",object("type","minecraft:levels_squared","added",0),"denominator",1/Math.max(1e-30,value));
            case 5 -> {
                double power=r.nextDouble(.6,1.8);
                yield object("type","minecraft:exponent","base",object("type","minecraft:linear","base",Math.pow(value,1/power),
                        "per_level_above_first",Math.pow(value,1/power)*growth),"power",power);
            }
            default -> object("type","minecraft:lookup","values",array(value,value*(1+growth),value*(1+2*growth)),"fallback",linear);
        };
    }
}
