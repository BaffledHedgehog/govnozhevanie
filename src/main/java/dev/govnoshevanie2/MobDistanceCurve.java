package dev.govnoshevanie2;

/** Small, deterministic distance curve shared by mob equipment scaling and its rules fixture. */
final class MobDistanceCurve {
    static final double BARE_SKELETON_DISTANCE = 3_000.0;
    static final double IRON_ANCHOR = 10_000.0;
    static final double NETHERITE_ANCHOR = 50_000.0;
    static final double LINEAR_ENCHANT_START = 100_000.0;
    static final double MAX_ENCHANT_DISTANCE = 30_000_000.0;
    static final int MAX_ENCHANT_LEVEL = 1_000;

    private MobDistanceCurve() {}

    static double horizontalDistance(double x, double z) {
        return Math.hypot(x, z);
    }

    static float armorChance(double distance) {
        return (float)Math.clamp(distance/50_000.0,0,1);
    }

    static float armorMaterialProgress(double distance) {
        if (distance <= BARE_SKELETON_DISTANCE) return 0;
        return (float) Math.min(1, (distance - BARE_SKELETON_DISTANCE)
                / (IRON_ANCHOR - BARE_SKELETON_DISTANCE));
    }

    static double armorDistance(double distance) { return distance * .5; }
    static int armorSpreadTier(int tier,float roll) {
        return Math.clamp(tier+(roll<.10f?-2:roll<.35f?-1:roll>.985f?1:0),0,6);
    }
    static int armorPieceTier(int tier,float roll) {
        return Math.clamp(tier+(roll<.10f?-2:roll<.45f?-1:roll>.90f?1:0),0,6);
    }
    static boolean rareOverenchant(int roll) { return roll==10_000; }
    static boolean allowOverenchant(double distance,int roll) {
        double progress=Math.clamp(distance/100_000.0,0,1);
        return roll>=10_000-10_000*progress*progress*progress;
    }

    static int enchantingTableLevel(double distance) {
        if (distance <= BARE_SKELETON_DISTANCE) return 0;
        return (int) Math.round(30 * Math.min(1, (distance - BARE_SKELETON_DISTANCE)
                / (IRON_ANCHOR - BARE_SKELETON_DISTANCE)));
    }

    /** Preserve the old curve through 100k; its 20-30 endpoint blends linearly into the cap. */
    static int enchantLevel(double distance, int vanillaMaximum, int roll) {
        int base = Math.clamp(vanillaMaximum, 1, MAX_ENCHANT_LEVEL);
        if (distance <= IRON_ANCHOR || Double.isNaN(distance)) return base;
        if (distance <= LINEAR_ENCHANT_START) return Math.min(MAX_ENCHANT_LEVEL, legacyLevel(distance, base, roll));
        int start = legacyLevel(LINEAR_ENCHANT_START, base, roll);
        double progress = (distance - LINEAR_ENCHANT_START) / (MAX_ENCHANT_DISTANCE - LINEAR_ENCHANT_START);
        return interpolate(start, MAX_ENCHANT_LEVEL, progress);
    }

    /** Original pure arithmetic, shared by early progression and provenance migration. */
    static int legacyLevel(double distance, int vanillaMaximum, int roll) {
        int boundedRoll = Math.clamp(roll, 0, 10_000);
        if (distance <= IRON_ANCHOR) return vanillaMaximum;
        int at50k = vanillaMaximum + 5 + (4 * boundedRoll) / 10_001;
        int at100k = 20 + (11 * boundedRoll) / 10_001;
        int at1m = 1_000 + (19_000 * boundedRoll) / 10_000;
        if (distance <= NETHERITE_ANCHOR) return interpolate(vanillaMaximum, at50k, (distance - IRON_ANCHOR) / 40_000.0);
        if (distance <= LINEAR_ENCHANT_START) return interpolate(at50k, at100k, (distance - NETHERITE_ANCHOR) / 50_000.0);
        if (distance <= 1_000_000.0) return interpolate(at100k, at1m, (distance - LINEAR_ENCHANT_START) / 900_000.0);
        return interpolate(at1m, 1_000_000, (distance - 1_000_000.0) / 29_000_000.0);
    }

    private static int interpolate(int from, int to, double progress) {
        return (int) Math.round(from + (to - from) * Math.max(0, Math.min(1, progress)));
    }
}
