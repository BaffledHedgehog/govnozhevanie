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
        new Equipment("trident","#minecraft:enchantable/trident","mainhand","loyalty","trident_return_acceleration"),
        new Equipment("trident","#minecraft:enchantable/trident","hand","riptide","trident_spin_attack_strength"),
        new Equipment("fishing","#minecraft:enchantable/fishing","hand","luck_of_the_sea","fishing_time_reduction"),
        new Equipment("odd","","hand","unbreaking","movement")
    };
    private NexusEnchantmentGenerator() {}

    static void generate(NexusCompiler c,NexusProfile p,List<String> ids) {
        generate(c,p,ids,"");
    }
    static void generate(NexusCompiler c,NexusProfile p,List<String> ids,String suffix) {
        var r=new SplittableRandom(p.seed()^0x454e4348414e54L);
        var names=new java.util.HashSet<Long>();
        int count=heavy(r,5,5,35);
        for(int i=0;i<count;i++) {
            var equipment=EQUIPMENT[r.nextInt(EQUIPMENT.length)];
            var id=p.key("enchantment/"+suffix+i);
            // Loot rolls its own unbounded quality. These are small per-level units,
            // so a finite registry catalogue never caps artifact quality.
            double utility=r.nextDouble(.5,1.5);
            double quality=NexusArtifactQuality.qualityFromUtility(utility);
            var effects=object();
            String primary=r.nextBoolean()?"universal":equipment.primary();
            // Structural work is bounded independently of numeric quality.
            var available=new ArrayList<>(NexusEnchantmentRules.secondary(equipment.category(),equipment.source()));
            available.remove(primary);
            int atoms=Math.min(r.nextInt(1,5),available.size()+1);
            double remaining=utility;
            for(int n=0;n<atoms;n++) {
                double share=n==atoms-1?remaining:remaining*r.nextDouble(.35,.8);remaining-=share;
                String component=n==0?primary:available.remove(r.nextInt(available.size()));
                beneficial(c,effects,equipment,component,share,r,id,n,n==0);
            }
            String items=equipment.items();
            Object supported=items.isEmpty()?array("minecraft:stick","minecraft:blaze_rod","minecraft:carrot_on_a_stick","minecraft:warped_fungus_on_a_stick","minecraft:brush"):items;
            int base=r.nextInt(1,26),step=r.nextInt(1,17),levels=NexusEnchantmentRules.maximumLevel(r::nextDouble);
            long name=NexusEnchantmentNames.draw(r,names);
            var j=object("description",NexusEnchantmentNames.json(name),
                    "supported_items",supported,"slots",array(equipment.slot()),"weight",r.nextInt(1,11),"max_level",levels,
                    "min_cost",object("base",base,"per_level_above_first",step),
                    "max_cost",object("base",base+r.nextInt(10,41),"per_level_above_first",step),
                    "anvil_cost",r.nextInt(1,9),"effects",effects);
            // Provisional enchantment tags are not bound yet. Explicit preceding IDs
            // retain native trident incompatibility without resolving a named tag here.
            if(equipment.source().equals("riptide")||equipment.source().equals("loyalty"))
                j.add("exclusive_set",c.enchantmentConflicts(Identifier.withDefaultNamespace(equipment.source())));
            c.enchantment(id,j,Identifier.withDefaultNamespace(equipment.source()));
            var saved=c.definitionView().get(c.definitionView().size()-1).getAsJsonObject();
            double actual=NexusArtifacts.forEnchantment(c.definitionView(),id.toString(),1).usefulness();
            saved.addProperty("artifact_quality",NexusArtifactQuality.qualityFromUtility(actual));saved.addProperty("artifact_utility",actual);
            saved.addProperty("artifact_category",equipment.category());saved.addProperty("artifact_profile",equipment.source());saved.addProperty("artifact_generator",4);saved.addProperty("artifact_balance",1);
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
        var pool=NexusEnchantmentRules.secondary(e.category(),e.source());return pool.get(r.nextInt(pool.size()));
    }

    private static void beneficial(NexusCompiler c,JsonObject effects,Equipment equipment,String component,double budget,SplittableRandom r,Identifier id,int atom,boolean primary) {
        switch(component) {
            case "universal" -> {
                var candidates=new ArrayList<>(NexusEnchantmentRules.universalAttributes());
                if(effects.has("minecraft:attributes"))for(var entry:effects.getAsJsonArray("minecraft:attributes"))candidates.remove(entry.getAsJsonObject().get("attribute").getAsString().replace("minecraft:",""));
                String attribute=candidates.get(r.nextInt(candidates.size()));
                double unit=switch(attribute){
                    case "max_health","mining_efficiency","safe_fall_distance","oxygen_bonus"->1;
                    case "armor","armor_toughness","attack_damage"->.4;
                    case "attack_speed","step_height","block_interaction_range","entity_interaction_range","luck"->.1;
                    case "movement_speed"->.004;
                    case "jump_strength","knockback_resistance","explosion_knockback_resistance","movement_efficiency","water_movement_efficiency","submerged_mining_speed","sneaking_speed","attack_knockback"->.02;
                    default->.05;
                };
                boolean reduction=attribute.equals("fall_damage_multiplier")||attribute.equals("burning_time");
                append(effects,"attributes",object("id",id+"/"+atom,"attribute","minecraft:"+attribute,"amount",linear((reduction?-1:1)*unit*(.5+budget),(reduction?-1:1)*unit*(.5+budget)*r.nextDouble(.5,1)),"operation","add_value"));
            }
            case "movement","mining","location_changed" -> {
                String attribute=component.equals("mining")?"block_break_speed":"movement_speed";
                if(!component.equals("location_changed")&&effects.has("minecraft:attributes")&&java.util.stream.StreamSupport.stream(effects.getAsJsonArray("minecraft:attributes").spliterator(),false).anyMatch(entry->entry.getAsJsonObject().get("attribute").getAsString().equals("minecraft:"+attribute))){
                    beneficial(c,effects,equipment,"universal",budget,r,id,atom,primary);break;
                }
                var modifier=object("id",id+"/"+atom,"attribute","minecraft:"+attribute,
                        "amount",growing(r,component.equals("mining")?.4+budget*.3:.02+budget*.02),"operation","add_multiplied_base");
                if(component.equals("location_changed")) {
                    modifier.addProperty("type","minecraft:attribute");append(effects,component,object("effect",modifier));
                } else append(effects,"attributes",modifier);
            }
            case "damage_immunity" -> append(effects,component,object("effect",object(),"requirements",object("type","minecraft:random_chance","chance",object("type","minecraft:enchantment_level","amount",object("type","minecraft:fraction","numerator",linear(budget,budget),"denominator",linear(200+budget,budget))))));
            case "post_attack","post_piercing_attack","projectile_spawned","tick","hit_block" -> entityEffect(c,effects,equipment,component,budget,r,id,atom);
            case "item_damage","ammo_use" -> append(effects,component,object("effect",object("type","minecraft:remove_binomial","chance",object("type","minecraft:fraction","numerator",linear(budget,budget),"denominator",linear(1+budget,budget)))));
            case "repair_with_xp" -> append(effects,component,object("effect",object("type","minecraft:multiply","factor",linear(2,1))));
            case "crossbow_charge_time" -> effects.add("minecraft:"+component,reduction(r,budget));
            case "projectile_spread","armor_effectiveness" -> append(effects,component,object("effect",reduction(r,budget)));
            case "trident_spin_attack_strength" -> effects.add("minecraft:"+component,object("type","minecraft:add","value",growing(r,.5+budget)));
            default -> {
                double scale=switch(component) {
                    case "damage_protection" -> 2;
                    case "damage","smash_damage_per_fallen_block" -> 1.5;
                    case "knockback" -> .2;
                    case "projectile_piercing","projectile_count" -> .5;
                    case "fishing_time_reduction" -> .7;
                    default -> 1;
                };
                boolean integer=List.of("projectile_piercing","projectile_count","trident_return_acceleration","fishing_luck_bonus","block_experience","mob_experience").contains(component);
                var value=integer?linear(1,1):growing(r,component.equals("damage_protection")?1+budget*.5:component.equals("damage")||component.equals("smash_damage_per_fallen_block")?.5+budget:budget*scale);
                if(component.equals("damage_protection"))value=linear(.35+.35*budget,.35+.35*budget);
                if(component.equals("knockback"))value=growing(r,.25+budget*.2);
                if(component.equals("fishing_time_reduction"))value=growing(r,2+budget*2);
                if(component.equals("equipment_drops"))value=object("type","minecraft:fraction","numerator",linear(.8,.8),"denominator",linear(21,1));
                var entry=object("effect",component.equals("damage_protection")?object("type","minecraft:add","value",value):integer&&r.nextBoolean()?object("type","minecraft:set","value",component.equals("projectile_count")?linear(2,1):value):positive(r,value));
                if(component.equals("equipment_drops")){entry.addProperty("enchanted","attacker");}
                append(effects,component,entry);
            }
        }
    }

    private static JsonObject linear(double base,double step){return object("type","minecraft:linear","base",base,"per_level_above_first",step);}
    private static void entityEffect(NexusCompiler c,JsonObject effects,Equipment equipment,String component,double budget,SplittableRandom r,Identifier id,int atom){
        JsonObject effect;
        if(component.equals("post_attack")){
            var damage=growing(r,.5+budget);
            effect=object("type","minecraft:damage_entity","damage_type","minecraft:thorns","min_damage",damage,"max_damage",damage);
        }else if(component.equals("tick")){
            String[] buffs={"speed","regeneration","resistance"};var duration=growing(r,2);
            effect=object("type","minecraft:apply_mob_effect","to_apply",array("minecraft:"+buffs[r.nextInt(buffs.length)]),"min_duration",duration,"max_duration",duration,"min_amplifier",linear(0,1),"max_amplifier",linear(0,1));
        }else if(component.equals("hit_block")){
            var program=Identifier.parse(id.toString().replace("/enchantment/","/program/")+"/hit/"+atom);
            c.program(program,object("chance",1,"operations",array(object("kind","heal","power",.5+budget,"duration",20))));
            effect=object("type","minecraft:run_function","function",program.toString());
        }else{
            effect=object("type","minecraft:apply_impulse","coordinate_scale",array(1,1,1),"direction",array(0,0,1),"magnitude",growing(r,.15+budget*.1));
        }
        var entry=object("effect",effect);
        if(component.equals("tick"))entry.add("requirements",object("type","minecraft:all_of","terms",array(chance(.35),object("type","minecraft:entity_properties","entity","this","predicate",object("minecraft:periodic_tick",40)))));
        if(component.equals("post_attack")){boolean armor=equipment.category().equals("armor");entry.addProperty("enchanted",armor?"victim":"attacker");entry.addProperty("affected",armor?"attacker":"victim");entry.add("requirements",chance(.25));}
        append(effects,component,entry);
    }

    private static JsonObject chance(double chance){return object("type","minecraft:random_chance","chance",chance);}
    private static void append(JsonObject effects,String component,JsonObject effect) {
        String key="minecraft:"+component;
        if(!effects.has(key))effects.add(key,new JsonArray());effects.getAsJsonArray(key).add(effect);
    }
    private static JsonElement growing(SplittableRandom r,double value){
        double growth=r.nextDouble(.5,1.0);var line=linear(value,value*growth);
        return switch(r.nextInt(6)){
            case 0->line;
            case 1->object("type","minecraft:fraction","numerator",linear(value*2,value*growth*2),"denominator",2);
            case 2->object("type","minecraft:clamped","value",line,"min",0,"max",Float.MAX_VALUE);
            case 3->object("type","minecraft:fraction","numerator",object("type","minecraft:levels_squared","added",0),"denominator",1/value);
            case 4->object("type","minecraft:exponent","base",linear(Math.sqrt(value),Math.sqrt(value)*growth),"power",2);
            default->object("type","minecraft:lookup","values",array(value,value*(1+growth),value*(1+2*growth)),"fallback",line);
        };
    }
    private static JsonObject positive(SplittableRandom r,JsonElement value){
        var add=object("type","minecraft:add","value",value);
        if(r.nextBoolean())return add;
        var multiplier=r.nextBoolean()?object("type","minecraft:multiply","factor",linear(1.05,.05)):object("type","minecraft:exponential","base",linear(1.05,.05),"exponent",1);
        return object("type","minecraft:all_of","effects",array(add,multiplier));
    }
    private static JsonObject reduction(SplittableRandom r,double budget) {
        var diminishing=object("type","minecraft:fraction","numerator",1,"denominator",linear(1+budget,budget));
        return r.nextBoolean()?object("type","minecraft:multiply","factor",diminishing):object("type","minecraft:exponential","base",diminishing,"exponent",1);
    }

}
