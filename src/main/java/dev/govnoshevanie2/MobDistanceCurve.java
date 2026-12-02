package dev.govnoshevanie2;

/** Small, deterministic distance curve shared by mob equipment scaling and its rules fixture. */
final class MobDistanceCurve {
    static final double BARE_SKELETON_DISTANCE = 3_000.0;
    static final double IRON_ANCHOR = 10_000.0;
    static final double NETHERITE_ANCHOR = 50_000.0;
    static final double HIGH_ENCHANT_ANCHOR = 100_000.0;
    static final double EXTREME_ENCHANT_ANCHOR = 1_000_000.0;

    private MobDistanceCurve() {}

    static double horizontalDistance(double x, double z) {
        return Math.hypot(x, z);
    }

    static float armorChance(double distance) {
        if (distance <= BARE_SKELETON_DISTANCE) return 0;
        return (float) Math.min(1, (distance - BARE_SKELETON_DISTANCE)
                / (IRON_ANCHOR - BARE_SKELETON_DISTANCE));
    }

    static int enchantingTableLevel(double distance) {
        if (distance <= BARE_SKELETON_DISTANCE) return 0;
        return (int) Math.round(30 * Math.min(1, (distance - BARE_SKELETON_DISTANCE)
                / (IRON_ANCHOR - BARE_SKELETON_DISTANCE)));
    }

    /** roll is in [0, 10_000], allowing the same curve to be checked without a Minecraft runtime. */
    static int enchantLevel(double distance, int vanillaMaximum, int roll) {
        int boundedRoll = Math.max(0, Math.min(10_000, roll));
        if (distance <= IRON_ANCHOR) return vanillaMaximum;
        int at50k = vanillaMaximum + 5 + (4 * boundedRoll) / 10_001;
        int at100k = 20 + (11 * boundedRoll) / 10_001;
        int at1m = 1_000 + (19_000 * boundedRoll) / 10_000;
        if (distance <= NETHERITE_ANCHOR) {
            double progress = (distance - IRON_ANCHOR) / (NETHERITE_ANCHOR - IRON_ANCHOR);
            return interpolate(vanillaMaximum, at50k, progress);
        }
        if (distance <= HIGH_ENCHANT_ANCHOR) {
            double progress = (distance - NETHERITE_ANCHOR) / (HIGH_ENCHANT_ANCHOR - NETHERITE_ANCHOR);
            return interpolate(at50k, at100k, progress);
        }
        if (distance <= EXTREME_ENCHANT_ANCHOR) {
            double progress = (distance - HIGH_ENCHANT_ANCHOR) / (EXTREME_ENCHANT_ANCHOR - HIGH_ENCHANT_ANCHOR);
            return interpolate(at100k, at1m, progress);
        }
        double progress = Math.min(1, (distance - EXTREME_ENCHANT_ANCHOR)
                / (30_000_000.0 - EXTREME_ENCHANT_ANCHOR));
        return interpolate(at1m, 1_000_000, progress);
    }

    private static int interpolate(int from, int to, double progress) {
        return (int) Math.round(from + (to - from) * Math.max(0, Math.min(1, progress)));
    }
}
