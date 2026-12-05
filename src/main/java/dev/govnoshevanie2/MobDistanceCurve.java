package dev.govnoshevanie2;

/** Small, deterministic distance curve shared by mob equipment scaling and its rules fixture. */
final class MobDistanceCurve {
    static final double BARE_SKELETON_DISTANCE = 3_000.0;
    static final double IRON_ANCHOR = 10_000.0;
    static final double NETHERITE_ANCHOR = 50_000.0;
    static final double MAX_ENCHANT_DISTANCE = 30_000_000.0;
    static final int MAX_ENCHANT_LEVEL = 1_000;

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

    /** Retain the saved-roll call contract, but never let it amplify the linear distance scale. */
    static int enchantLevel(double distance, int vanillaMaximum, int roll) {
        int base = Math.clamp(vanillaMaximum, 1, MAX_ENCHANT_LEVEL);
        if (distance <= IRON_ANCHOR || Double.isNaN(distance)) return base;
        double progress = (distance - IRON_ANCHOR) / (MAX_ENCHANT_DISTANCE - IRON_ANCHOR);
        return interpolate(base, MAX_ENCHANT_LEVEL, progress);
    }

    private static int interpolate(int from, int to, double progress) {
        return (int) Math.round(from + (to - from) * Math.max(0, Math.min(1, progress)));
    }
}
