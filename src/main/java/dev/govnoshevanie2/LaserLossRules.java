package dev.govnoshevanie2;

/** Fixed-point distance loss arithmetic, kept independent of Minecraft for rules probes. */
final class LaserLossRules {
    static final long SCALE = 1_000_000L;
    static final long FRACTION_MASK = (1L << 20) - 1;

    private LaserLossRules() {}

    /** Packs whole-energy due in the high bits and the persisted sub-energy remainder below. */
    static long step(long distanceSquared, long fraction) {
        long rate = Math.round(Math.sqrt(distanceSquared) * 100_000.0);
        long total = Math.max(0, Math.min(SCALE - 1, fraction)) + rate;
        return (Math.min(Integer.MAX_VALUE, total / SCALE) << 20) | (total % SCALE);
    }
}
