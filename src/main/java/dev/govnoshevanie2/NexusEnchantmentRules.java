package dev.govnoshevanie2;

import java.util.List;
import java.util.function.DoubleSupplier;

/** Pure compatibility policy for fresh revision-three native definitions. */
public final class NexusEnchantmentRules {
    private NexusEnchantmentRules() {}
    public static int maximumLevel(DoubleSupplier random){return (int)Math.min(255,1L+NexusRarity.count(random,.79));}
    public static List<String> universalAttributes(){return List.of("max_health","armor","armor_toughness","attack_damage","attack_speed","attack_knockback","movement_speed","jump_strength","step_height","safe_fall_distance","fall_damage_multiplier","burning_time","knockback_resistance","explosion_knockback_resistance","block_break_speed","mining_efficiency","block_interaction_range","entity_interaction_range","oxygen_bonus","movement_efficiency","water_movement_efficiency","submerged_mining_speed","sneaking_speed","luck");}
    public static List<String> withUniversal(List<String> nativePool){var pool=new java.util.ArrayList<>(nativePool);pool.add("universal");return List.copyOf(pool);}
    public static List<String> secondary(String profile,String source){
        if(source.equals("riptide"))return withUniversal(List.of("trident_spin_attack_strength","item_damage","repair_with_xp","tick"));
        return withUniversal(switch(profile){
            case "armor"->List.of("damage_protection","repair_with_xp","item_damage","movement","location_changed","damage_immunity","tick","post_attack");
            case "tool"->List.of("mining","block_experience","repair_with_xp","item_damage","tick");
            case "bow"->List.of("damage","knockback","ammo_use","item_damage","repair_with_xp","projectile_spawned");
            case "crossbow"->List.of("damage","knockback","projectile_piercing","projectile_spread","projectile_count","crossbow_charge_time","ammo_use","item_damage","repair_with_xp","projectile_spawned");
            case "trident"->List.of("damage","trident_return_acceleration","item_damage","repair_with_xp","hit_block","post_attack");
            case "fishing"->List.of("fishing_luck_bonus","fishing_time_reduction","item_damage","repair_with_xp","tick");
            case "odd"->List.of("movement","location_changed","tick");
            default->source.equals("lunge")?List.of("damage","knockback","armor_effectiveness","equipment_drops","mob_experience","item_damage","repair_with_xp","post_piercing_attack"):List.of("damage","knockback","armor_effectiveness","equipment_drops","mob_experience","item_damage","repair_with_xp","post_attack");
        });
    }
}
