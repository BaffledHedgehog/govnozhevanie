package dev.govnoshevanie2;

import java.util.List;

/** Values are additive; percentages are fractions, never percentage points. */
public final class ArtifactStats {
    public record Stat(String id, double base, boolean percent) {
        public String key() { return "artifact.stat." + id; }
        public double baseAtValue(double value) { return rolledBase(value,false); }
        public double rolledBase(double value, boolean relative) {
            double units=id.equals("attack_speed")?4:id.equals("movement_speed")?.1:id.equals("gravity_reduction")?.08:1;
            return (relative?.02:base*units*flatScale(id))*Math.sqrt(Math.max(0,value))*highValueScale(value);
        }
    }
    private static Stat flat(String id, double base) { return new Stat(id, base, false); }
    private static Stat ratio(String id, double base) { return new Stat(id, base, true); }
    private static final List<Stat> CATALOG = List.of(
        flat("max_health", .7), flat("armor", .12), flat("armor_toughness", .08),
        flat("attack_damage", .12), ratio("attack_speed", .004), flat("attack_knockback", .008),
        ratio("movement_speed", .004), ratio("block_break_speed", .008),
        flat("mining_efficiency", .15), flat("block_interaction_range", .015), flat("entity_interaction_range", .015),
        flat("jump_strength", .001), flat("step_height", .008), flat("safe_fall_distance", .08),
        ratio("fall_damage_reduction", .01), ratio("burning_time_reduction", .01), ratio("gravity_reduction", .004),
        flat("knockback_resistance", .003), flat("explosion_knockback_resistance", .003),
        flat("luck", .08), flat("oxygen_bonus", .08), flat("movement_efficiency", .003),
        flat("water_movement_efficiency", .003), flat("submerged_mining_speed", .006),
        flat("sneaking_speed", .003), flat("sweeping_damage_ratio", .003),
        flat("smelting_output", .025), flat("smelting_experience", .08), flat("smelting_speed", .04),
        flat("regeneration", .012), flat("food_regeneration", .012), flat("saturation_regeneration", .012),
        ratio("hunger_reduction", .008), ratio("protection", .004), ratio("void_protection", .012),
        ratio("electric_protection", .012), ratio("melee_protection", .008), ratio("projectile_protection", .008),
        ratio("fire_protection", .008), ratio("explosion_protection", .008), ratio("magic_protection", .008),
        ratio("thrown_speed", .008), ratio("bow_power", .008), flat("bow_punch", .012),
        flat("flame_duration", .06), ratio("barehand_damage", .012), ratio("axe_damage", .008),
        ratio("sword_damage", .008), ratio("critical_chance", .002), flat("critical_bonus", .056),
        ratio("lifesteal", .001), flat("vein_blocks", .5), flat("fortune", .025), flat("looting", .025),
        ratio("unbreaking", .012), flat("mending", .025),
        ratio("experience_bonus", .008), flat("thorns", .025), flat("melee_fire", .15),
        ratio("undead_damage", .012),
        ratio("arthropod_damage", .012), ratio("aquatic_damage", .012),
        flat("piercing", .025), ratio("infinity", .003),
        ratio("multishot", .003), ratio("enchantment_resistance", .008),
        ratio("soul_speed", .008), flat("lunge", .025),
        flat("post_hit_immunity", .025), flat("jump_critical_bonus", .008), flat("evasion", .08),
        flat("enchantment_strength", .025), flat("potion_strength", .025),
        flat("pickup_radius", .15), flat("experience_pickup_radius", .15), flat("chest_loot", .025),
        flat("crop_growth", .008), flat("animal_breeding_recovery", .008), flat("villager_restock", .008),
        flat("food_use_speed", .008), flat("food_nutrition", .008), flat("food_saturation", .008),
        flat("beneficial_duration", .008), flat("harmful_duration_reduction", .008), flat("stun_resistance", .008),
        flat("suffocation_protection", .012), flat("drowning_protection", .012), flat("freezing_protection", .012),
        flat("elytra_collision_protection", .012), flat("shield_raise_speed", .008), flat("shield_angle", .008),
        flat("shield_disable_reduction", .008), flat("shield_reflect", .003), flat("shield_knockback", .012),
        flat("air_control", .008), flat("elytra_control", .008), flat("firework_duration", .06), flat("extra_jumps", .025),
        flat("projectile_homing", .008), flat("projectile_ricochets", .025),
        flat("projectile_gravity_reduction", .008), flat("projectile_drag_reduction", .008),
        flat("dash_distance", .008), flat("dash_momentum", .008), flat("ability_recovery", .008),
        flat("ability_radius", .008), flat("ability_charges", .025), flat("kill_cooldown_refund", .06),
        flat("range_damage", .008), flat("backstab_damage", .008), flat("first_hit_damage", .008),
        flat("low_health_damage", .008), flat("combo_damage", .002), flat("crowd_damage", .002),
        flat("kill_absorption", .08), flat("ability_charge_preservation", .003),
        flat("melee_magic", .08), flat("ranged_magic", .08), flat("melee_void", .08), flat("ranged_void", .08),
        flat("melee_fire_bonus", .08), flat("ranged_fire_bonus", .08), flat("melee_fall", .08), flat("ranged_fall", .08),
        flat("melee_piercing", .08), flat("ranged_piercing", .08), flat("melee_explosion", .08), flat("ranged_explosion", .08)
    );
    public static List<Stat> catalog() { return CATALOG; }
    /** Keep ordinary artifacts unchanged; valuable rolls gain strength beyond square-root growth. */
    public static double highValueScale(double original){return original<=64?1:Math.pow(original/64,.15);}
    /** Version-two balance uses native units; healing and immunity stay more conservative. */
    public static double flatScale(String id) { return switch(canonical(id)) {
        case "max_health","regeneration","food_regeneration","saturation_regeneration","post_hit_immunity" -> 2;
        case "gravity_reduction","fall_damage_reduction","burning_time_reduction","oxygen_bonus",
                "flame_duration","melee_fire","firework_duration","kill_cooldown_refund","lifesteal" -> 3;
        case "movement_speed","attack_knockback","safe_fall_distance","critical_chance" -> 5;
        case "block_interaction_range","entity_interaction_range","knockback_resistance","explosion_knockback_resistance",
                "movement_efficiency","water_movement_efficiency","sweeping_damage_ratio" -> 6;
        case "jump_strength","step_height" -> 10;
        default -> 4;
    }; }
    public static String canonical(String id) { return id.endsWith("%")?id.substring(0,id.length()-1):id; }
    public static boolean relative(String id) { return id.endsWith("%"); }
    /** Decode-only saved rolls; plannedData replaces these before bonuses or lore are produced. */
    private static final List<Stat> RETIRED=List.of(flat("flying_speed",0),flat("vein_radius",0),flat("ranged_fire",0),
            flat("max_absorption",.25),flat("frost_walker",.025),ratio("silk_touch",.003),
            ratio("armor_breach",.008),flat("mace_density",.025),ratio("quick_charge",.008),flat("fishing_luck",.025),
            flat("lure",.08),flat("loyalty",.025),ratio("riptide_strength",.008),ratio("channeling",.003),flat("wind_burst",.025));
    public static boolean active(String id) { return CATALOG.stream().anyMatch(s->s.id().equals(canonical(id))); }
    public static Stat find(String id) { return CATALOG.stream().filter(s -> s.id().equals(canonical(id))).findFirst()
            .orElseGet(()->RETIRED.stream().filter(s->s.id().equals(canonical(id))).findFirst().orElse(null)); }
    private ArtifactStats() {}
}
