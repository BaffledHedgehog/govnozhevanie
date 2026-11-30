package dev.govnoshevanie2;

/** Fixed-point work arithmetic shared by living-drill production and its crack timer. */
public final class DrillWorkRate {
    public static final int BASELINE_HARDNESS_MILLI = 3_000;
    private static final int MIN_HARDNESS_MILLI = 100;

    private DrillWorkRate() { }

    public static int hardnessMilli(float hardness) {
        if (!Float.isFinite(hardness)) return BASELINE_HARDNESS_MILLI;
        return clampHardness(Math.max(MIN_HARDNESS_MILLI, Math.round(hardness * 1_000.0f)));
    }

    public static int averageHardnessMilli(long sum, int count) {
        if (count <= 0) return BASELINE_HARDNESS_MILLI;
        long boundedSum = Math.max(0, sum);
        long average = boundedSum / count;
        if ((boundedSum % count) * 2 >= count) average++;
        return clampHardness((int)Math.min(Integer.MAX_VALUE, average));
    }

    static int clampHardness(int hardnessMilli) {
        return Math.max(MIN_HARDNESS_MILLI, hardnessMilli);
    }

    /** Adds elapsed work while retaining the fractional part in units of {@code hardnessMilli}. */
    public static Progress accrue(long credit, long remainder, long elapsed, int patchRate, int hardnessMilli) {
        int hardness = clampHardness(hardnessMilli);
        if (elapsed <= 0 || patchRate <= 0)
            return new Progress(Math.max(0, credit), Math.max(0, Math.min(remainder, hardness - 1L)));
        long numerator = saturatedAdd(
                saturatedMultiply(saturatedMultiply(elapsed, patchRate), BASELINE_HARDNESS_MILLI),
                Math.max(0, Math.min(remainder, hardness - 1L)));
        long added = numerator / hardness;
        return new Progress(saturatedAdd(Math.max(0, credit), added), numerator % hardness);
    }

    /** Preserves the fractional work when the patch's average hardness changes. */
    public static long rebaseRemainder(long remainder, int oldHardnessMilli, int newHardnessMilli) {
        int oldHardness = clampHardness(oldHardnessMilli);
        int newHardness = clampHardness(newHardnessMilli);
        long bounded = Math.max(0, Math.min(remainder, oldHardness - 1L));
        return (bounded * newHardness) / oldHardness;
    }

    /** Ticks needed for work at patchRate * baselineHardness / hardness. */
    public static long ticksForWork(long work, int patchRate, int hardnessMilli) {
        if (work <= 0 || patchRate <= 0) return 0;
        return ticksUntilWork(work, 0, 0, patchRate, hardnessMilli);
    }

    public static long ticksUntilWork(long target, long credit, long remainder,
                                      int patchRate, int hardnessMilli) {
        long missing = Math.max(0, target - Math.max(0, credit));
        if (missing == 0 || patchRate <= 0) return 0;
        int hardness = clampHardness(hardnessMilli);
        long numerator = saturatedMultiply(missing, hardness);
        long fraction = Math.max(0, Math.min(remainder, hardness - 1L));
        if (numerator != Long.MAX_VALUE) numerator = Math.max(0, numerator - fraction);
        long denominator = (long)patchRate * BASELINE_HARDNESS_MILLI;
        return numerator / denominator + (numerator % denominator == 0 ? 0 : 1);
    }

    private static long saturatedMultiply(long a, long b) {
        if (a <= 0 || b <= 0) return 0;
        return a > Long.MAX_VALUE / b ? Long.MAX_VALUE : a * b;
    }

    private static long saturatedAdd(long a, long b) {
        return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b;
    }

    public record Progress(long credit, long remainder) { }
}
