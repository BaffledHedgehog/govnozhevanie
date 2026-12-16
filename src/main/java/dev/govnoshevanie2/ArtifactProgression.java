package dev.govnoshevanie2;

import java.util.Random;

/** Pure, reproducible progression: the original value and seed never change. */
public final class ArtifactProgression {
    private ArtifactProgression() {}
    public static double initialValue(double summedQuality, long seed) {
        double factor = .5 + new Random(seed ^ 0x26A93EF47B1D508CL).nextDouble();
        return Math.min(Double.MAX_VALUE, summedQuality * factor);
    }
    public static double displayedQuality(double quality) {
        return java.math.BigDecimal.valueOf(Math.max(0, quality)).setScale(3, java.math.RoundingMode.HALF_UP).doubleValue();
    }
    public static long craftingSeed(java.util.List<String> input) {
        var signatures = new java.util.ArrayList<>(input);
        java.util.Collections.sort(signatures);
        long seed = 0xcbf29ce484222325L;
        for (String signature : signatures) {
            for (int i = 0; i < signature.length(); i++) { seed ^= signature.charAt(i); seed *= 0x100000001b3L; }
            seed ^= 255; seed *= 0x100000001b3L;
        }
        return seed;
    }
    public static double maximum(double original) { return Math.min(Double.MAX_VALUE, original * 20); }
    public static int level(double original, double value) {
        if (!(original > 0) || !Double.isFinite(original)) return 0;
        double span = maximum(original) - original;
        return span > 0 ? (int)Math.clamp(Math.floor(((value - original) / span) * 20 + 1e-10), 0, 20) : 0;
    }
    public static double threshold(double original, int level) { return original + (maximum(original) - original) * (Math.clamp(level, 0, 20) / 20d); }
    public static double progress(double original, double value) { double span = maximum(original) - original; return span > 0 ? Math.clamp((value - original) / span, 0, 1) : 0; }
    public static double[] multipliers(long seed, int level, int substats) {
        double[] result = new double[substats + 1];
        java.util.Arrays.fill(result, 1);
        Random random = new Random(seed ^ 0x59C318AF72D460E1L);
        for (int i = 0; i < Math.clamp(level, 0, 20); i++) {
            result[0] *= 1 + (4 + random.nextInt(5)) / 100d;
            int sub = 1 + random.nextInt(substats);
            result[sub] *= 1 + (2 + random.nextInt(9)) / 100d;
        }
        return result;
    }
}
