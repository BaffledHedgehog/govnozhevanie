package dev.govnoshevanie2;

public final class DrillWorkRateRulesTest {
    private DrillWorkRateRulesTest() { }

    public static void run() {
        int coal = DrillWorkRate.hardnessMilli(3.0f);
        int deepslateCoal = DrillWorkRate.hardnessMilli(4.5f);
        int quartz = DrillWorkRate.hardnessMilli(3.0f);
        int ancientDebris = DrillWorkRate.hardnessMilli(30.0f);
        equal(3_000, coal, "coal baseline hardness");
        equal(4_500, deepslateCoal, "deepslate coal hardness");
        equal(3_000, quartz, "quartz baseline hardness");
        equal(30_000, ancientDebris, "ancient debris hardness");

        equal(600, DrillWorkRate.ticksForWork(4_800, 8, coal), "coal production baseline");
        equal(900, DrillWorkRate.ticksForWork(4_800, 8, deepslateCoal), "deepslate coal two-thirds rate");
        equal(600, DrillWorkRate.ticksForWork(4_800, 8, quartz), "quartz matches coal rate");
        equal(6_000, DrillWorkRate.ticksForWork(4_800, 8, ancientDebris), "ancient debris one-tenth rate");

        int mixedCoalAndDeep = DrillWorkRate.averageHardnessMilli(coal + deepslateCoal, 2);
        equal(3_750, mixedCoalAndDeep, "mixed patch arithmetic mean hardness");
        equal(750, DrillWorkRate.ticksForWork(4_800, 8, mixedCoalAndDeep), "mixed patch weighted output rate");
        int mixedCoalAndDebris = DrillWorkRate.averageHardnessMilli(coal + ancientDebris, 2);
        equal(16_500, mixedCoalAndDebris, "mixed patch is count weighted");

        DrillWorkRate.Progress progress = DrillWorkRate.accrue(0, 0, 899, 8, deepslateCoal);
        equal(4_794, progress.credit(), "deepslate fraction retained before roll");
        equal(3_000, progress.remainder(), "deepslate fractional work retained");
        equal(1, DrillWorkRate.ticksUntilWork(4_800, progress.credit(), progress.remainder(), 8, deepslateCoal),
                "crack/work timer reaches the exact production tick");
        progress = DrillWorkRate.accrue(progress.credit(), progress.remainder(), 1, 8, deepslateCoal);
        equal(4_800, progress.credit(), "deepslate produces after 900 ticks");
        equal(0, progress.remainder(), "exact deepslate roll has no leftover work");

        DrillWorkRate.Progress partial = DrillWorkRate.accrue(0, 0, 1, 8, deepslateCoal);
        long carried = DrillWorkRate.rebaseRemainder(partial.remainder(), deepslateCoal, coal);
        DrillWorkRate.Progress changed = DrillWorkRate.accrue(partial.credit(), carried, 1, 8, coal);
        equal(13, changed.credit(), "hardness change preserves completed work");
        equal(1_000, changed.remainder(), "hardness change preserves fractional work");

        DrillWorkRate.Progress saturated = DrillWorkRate.accrue(Long.MAX_VALUE - 1, 0,
                Long.MAX_VALUE, Integer.MAX_VALUE, 100);
        equal(Long.MAX_VALUE, saturated.credit(), "large catch-up saturates without overflow");
        System.out.println("DrillWorkRateRulesTest PASS: coal, deepslate, quartz, debris, mixed patches, timing and catch-up.");
    }

    private static void equal(long expected, long actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": " + actual + " expected " + expected);
    }
}
