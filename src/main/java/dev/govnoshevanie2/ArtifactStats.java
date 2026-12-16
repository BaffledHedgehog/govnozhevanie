package dev.govnoshevanie2;

import java.util.List;

/** Values are additive; percentages are fractions, never percentage points. */
public final class ArtifactStats {
    public record Stat(String id, double base, boolean percent) {
        public String key() { return "artifact.stat." + id; }
        public double baseAtValue(double value) { return base * Math.sqrt(Math.max(0, value)); }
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
        flat("sneaking_speed", .003), flat("sweeping_damage_ratio", .003), flat("max_absorption", .25),
        flat("regeneration", .012), flat("food_regeneration", .012), flat("saturation_regeneration", .012),
        ratio("hunger_reduction", .008), ratio("protection", .004), ratio("void_protection", .012),
        ratio("electric_protection", .012), ratio("melee_protection", .008), ratio("projectile_protection", .008),
        ratio("fire_protection", .008), ratio("explosion_protection", .008), ratio("magic_protection", .008),
        ratio("thrown_speed", .008), ratio("bow_power", .008), flat("bow_punch", .012),
        flat("flame_duration", .06), ratio("barehand_damage", .012), ratio("axe_damage", .008),
        ratio("sword_damage", .008), ratio("critical_chance", .002), ratio("critical_bonus", .008),
        ratio("lifesteal", .001), flat("vein_blocks", .5), flat("fortune", .025), flat("looting", .025),
        ratio("unbreaking", .012), flat("mending", .025), flat("frost_walker", .025),
        ratio("experience_bonus", .008), flat("thorns", .025), flat("melee_fire", .15),
        ratio("armor_breach", .008), flat("mace_density", .025), ratio("undead_damage", .012),
        ratio("arthropod_damage", .012), ratio("aquatic_damage", .012),
        flat("piercing", .025), ratio("quick_charge", .008), flat("fishing_luck", .025),
        flat("lure", .08), flat("loyalty", .025), ratio("riptide_strength", .008),
        ratio("channeling", .003), ratio("infinity", .003), ratio("silk_touch", .003),
        ratio("multishot", .003), ratio("enchantment_resistance", .008),
        ratio("soul_speed", .008), flat("wind_burst", .025), flat("lunge", .025),
        flat("post_hit_immunity", .025)
    );
    public static List<Stat> catalog() { return CATALOG; }
    public static Stat find(String id) { return CATALOG.stream().filter(s -> s.id().equals(id)).findFirst().orElse(null); }
    private ArtifactStats() {}
}
