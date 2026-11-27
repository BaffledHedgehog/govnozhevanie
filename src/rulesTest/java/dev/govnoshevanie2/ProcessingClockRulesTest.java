package dev.govnoshevanie2;

public final class ProcessingClockRulesTest {
    private ProcessingClockRulesTest() {}

    public static void run() {
        equal(0, ProcessingClock.elapsed(100, -1), "legacy clock");
        equal(0, ProcessingClock.elapsed(100, 100), "same tick");
        equal(0, ProcessingClock.elapsed(101, 100), "ordinary next tick");
        equal(1, ProcessingClock.elapsed(102, 100), "one missing tick");
        equal(0, ProcessingClock.elapsed(99, 100), "backwards time");
        equal(Long.MAX_VALUE - 2, ProcessingClock.elapsed(Long.MAX_VALUE, 1), "large gap");

        equal(0, ProcessingClock.due(100, -1, 20), "legacy periodic cursor");
        equal(0, ProcessingClock.due(100, 100, 20), "period not elapsed");
        equal(3, ProcessingClock.due(161, 100, 20), "complete periods");
        equal(0, ProcessingClock.due(99, 100, 20), "backwards periodic cursor");
        equal(0, ProcessingClock.due(200, 100, 0), "zero period");
        equal(0, ProcessingClock.due(Long.MAX_VALUE, 0, -5), "negative period");

        equal(0, ProcessingClock.furnaceActiveTicks(20, 1, 0, 10), "fuel boundary tick");
        equal(1, ProcessingClock.furnaceActiveTicks(20, 2, 9, 10), "craft boundary");
        equal(4, ProcessingClock.furnaceActiveTicks(20, 5, 0, 10), "final fuel tick is not productive");
        equal(8, ProcessingClock.coolProgress(1, 10, 200), "one cooling tick");
        equal(0, ProcessingClock.coolProgress(5, 9, 200), "cooling reaches zero");
        equal(20, ProcessingClock.coolProgress(1, 30, 20), "cooling clamps to recipe time");
        equal(0, ProcessingClock.coolProgress(Long.MAX_VALUE, Integer.MAX_VALUE, 200), "large cooling gap");
        for (int i = 0; i < 20_000; i++) {
            long available = nextInt(100) + 1;
            long burn = nextInt(100) + 1;
            long total = nextInt(100) + 1;
            long progress = nextInt(120);
            equal(scalarActiveTicks(available, burn, progress, total),
                    ProcessingClock.furnaceActiveTicks(available, burn, progress, total),
                    "event jump disagrees with scalar tick model");
        }
        System.out.println("ProcessingClockRulesTest PASS: legacy, adjacent, delayed, backwards and large elapsed times.");
    }

    private static long scalarActiveTicks(long available, long burn, long progress, long total) {
        long ticks = 0;
        while (ticks < available && burn - ticks > 1 && progress + ticks < total) ticks++;
        if (ticks == 0 && available > 0 && burn > 1 && progress >= total) return 1;
        return ticks;
    }

    private static long nextInt(int bound) {
        state ^= state << 13;
        state ^= state >>> 7;
        state ^= state << 17;
        return Long.remainderUnsigned(state, bound);
    }

    private static long state = 0x5EED_C0FFEE_26L;

    private static void equal(long expected, long actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": " + actual + " expected " + expected);
    }
}
