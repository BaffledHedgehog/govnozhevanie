package dev.govnoshevanie2;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/** Explanations use the same rating conversions as execution, without rerolling stats. */
final class ArtifactStatLore {
    static final String PREFIX = "artifact.effect.";
    private ArtifactStatLore() {}
    private static final java.util.Set<String> SECOND = java.util.Set.of("enchantment_resistance","potion_strength");

    static List<Component> describe(String id, double value, boolean relative) {
        var rows = new ArrayList<Component>();
        if (relative) {
            boolean reduction = java.util.Set.of("fall_damage_reduction", "burning_time_reduction", "gravity_reduction").contains(id);
            rows.add(Content.description(reduction ? "artifact.relative_reduction" : "artifact.relative", n(value * 100)));
            if (!ArtifactPassives.relativeUsefulAlone(id)) rows.add(Content.description("artifact.relative_requires_flat"));
            return rows;
        }
        double chance = ArtifactPassives.probability(value) * 100;
        Object special = switch (id) {
            case "evasion" -> n(Math.sqrt(value) / (19 + Math.sqrt(value)) * 100);
            case "extra_jumps", "projectile_ricochets", "ability_charges", "vein_blocks", "fortune", "looting", "chest_loot", "piercing", "enchantment_strength" -> fractional(value);
            case "movement_speed" -> n(value / .1 * 100);
            case "critical_bonus" -> n(1.5 + value);
            case "air_control" -> n(value * .008);
            case "elytra_control", "projectile_homing" -> n(ArtifactPassives.probability(value * .008) * 100);
            default -> n(value);
        };
        Object[] args = {n(value), n(value * 100), n(chance), n(1 + value), n(Math.floor(value)), n((value - Math.floor(value)) * 100), special};
        rows.add(Content.description(PREFIX + id, args));
        if (SECOND.contains(id)) rows.add(Content.description(PREFIX + id + ".2", args));
        return rows;
    }

    /** A fractional count is a real additional roll, never a promised rounded item. */
    private static Component fractional(double value) {
        double whole = Math.floor(value), fraction = value - whole;
        if (fraction == 0) return Component.literal(n(whole));
        return Content.description(whole == 0 ? "artifact.count_chance" : "artifact.count_extra", n(whole), n(fraction * 100));
    }
    private static String n(double value) { return NexusRelicLore.n(value); }
}
