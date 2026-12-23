package dev.govnoshevanie2;

import java.util.Random;

/** Pure, reproducible progression: the original value and seed never change. */
public final class ArtifactProgression {
    private ArtifactProgression() {}
    public static double initialValue(double summedQuality, long seed) {
        double factor = 1 + .5 * new Random(seed ^ 0x26A93EF47B1D508CL).nextDouble();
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
    /** Credited progress per raw donor value; the target's original value never changes. */
    public static double upgradeMultiplier(double original){return Math.sqrt(Math.max(1,original/64));}
    public static double rawNeeded(double original,double value,int nextLevel){
        return Math.max(0,threshold(original,nextLevel)-value)/upgradeMultiplier(original);
    }
    public static int level(double original, double value) {
        if (!(original > 0) || !Double.isFinite(original)) return 0;
        double span = maximum(original) - original;
        return span > 0 ? (int)Math.clamp(Math.floor(((value - original) / span) * 20 + 1e-10), 0, 20) : 0;
    }
    public static double threshold(double original, int level) { return original + (maximum(original) - original) * (Math.clamp(level, 0, 20) / 20d); }
    public static double progress(double original, double value) { double span = maximum(original) - original; return span > 0 ? Math.clamp((value - original) / span, 0, 1) : 0; }
    public static int substatCount(int initialSubstats, int level) {
        return Math.min(4, Math.clamp(initialSubstats, 2, 4) + Math.clamp(level, 0, 20) / 4);
    }
    public static double[] multipliers(long seed, int level, int substats) {
        double[] result = new double[5];
        java.util.Arrays.fill(result, 1);
        Random random = new Random(seed ^ 0x59C318AF72D460E1L);
        int count = Math.clamp(substats, 2, 4);
        for (int i = 0; i < Math.clamp(level, 0, 20); i++) {
            // Growth rolls add fractions of the original stat: mean x5 at level20.
            result[0] += (16 + random.nextInt(9)) / 100d;
            if ((i + 1) % 4 != 0) continue;
            int sub = 1 + random.nextInt(4);
            double increase = (80 + random.nextInt(41)) / 100d;
            if (count < 4) count++;
            else result[sub] += increase;
        }
        return result;
    }
}
