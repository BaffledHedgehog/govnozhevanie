package dev.govnoshevanie2;

final class TpsHistoryRulesTest {
    private static long now;
    static void run() {
        var history = new TpsHistory(); history.reset(0); now = 0;
        sample(history, 60, 20);
        require(history.average(0), 20); require(history.average(1), 20); require(history.average(2), 20);
        sample(history, 5, 10);
        require(history.average(0), 10); require(history.average(1), 1150.0 / 60);
        require(history.average(2), 1250.0 / 65);
        sample(history, 835, 20);
        require(history.average(0), 20); require(history.average(1), 20);
        require(history.average(2), 17950.0 / 900);
        now += 10_000_000_000L; history.advanceTo(now);
        require(history.average(0), 0); require(history.average(1), 1000.0 / 60);
        now += 1_000_000_000_000L; history.advanceTo(now);
        require(history.average(0), 0); require(history.average(1), 0); require(history.average(2), 0);
        sample(history, 5, 100);
        require(history.average(0), 100); require(history.average(1), 500.0 / 60);
        history.advanceTo(0);
        require(history.average(0), 0);
        System.out.println("TpsHistoryRulesTest PASS: real 5/60/900-second windows, warmup, lag gaps, rollover and variable tick rates.");
    }
    private static void sample(TpsHistory history, int seconds, int rate) {
        for (int i = 0; i < seconds * rate; i++) { history.tick(now); now += 1_000_000_000L / rate; }
        history.advanceTo(now);
    }
    private static void require(double actual, double expected) {
        if (Math.abs(actual - expected) > 1e-9) throw new AssertionError(actual + " != " + expected);
    }
}
