package dev.govnoshevanie2;

/** Pure radial frequency curve shared by structure placement and native rules checks. */
public final class WorldDecayStructureRules {
    private static final double LOG_1_5 = Math.log(1.5);
    private static final double MAX_EXPONENT = 40.0;

    private WorldDecayStructureRules() {}

    public static double frequencyFactor(double distance) {
        if (!(distance > 0.0)) return 1.0;
        double exponent = distance / 100_000.0 * LOG_1_5;
        return exponent >= MAX_EXPONENT ? Math.exp(MAX_EXPONENT) : Math.exp(exponent);
    }

    public static double effectiveFrequency(double original, double factor) {
        return Math.min(1.0, original * factor);
    }

    public static double geometryFactor(double originalFrequency, double factor) {
        return Math.max(1.0, originalFrequency * factor);
    }

    public static double extraCellProbability(double factor, int capacity) {
        return capacity <= 1 ? 0.0 : Math.clamp((Math.min(factor, capacity) - 1.0) / (capacity - 1.0), 0.0, 1.0);
    }

    public static boolean selectsExtraCell(long seed, int salt, int gridX, int gridZ, int subX, int subZ,
                                           double probability) {
        return unitHash(seed, salt, gridX, gridZ, subX, subZ) < probability;
    }

    private static double unitHash(long seed, int salt, int x, int z, int subX, int subZ) {
        long hash = mix(seed ^ (long) salt * 0x9e3779b97f4a7c15L ^ (long) x * 0x632be59bd9b4e019L
                ^ (long) z * 0xc6bc279692b5cc83L ^ (long) subX * 0x94d049bb133111ebL
                ^ (long) subZ * 0xbf58476d1ce4e5b9L);
        return (hash >>> 11) * 0x1.0p-53;
    }

    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
