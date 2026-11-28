package dev.govnoshevanie2;

import java.util.Arrays;

/** Wall-clock second buckets; fixed memory and constant work on ordinary ticks. */
final class TpsHistory {
    private static final long SECOND = 1_000_000_000L;
    private static final int[] WINDOWS = {5, 60, 900};
    private final long[] buckets = new long[900];
    private final long[] totals = new long[3];
    private long boundary, current;
    private int next, count;

    void reset(long now) {
        Arrays.fill(buckets, 0); Arrays.fill(totals, 0);
        boundary = now; current = 0; next = count = 0;
    }

    void tick(long now) { advanceTo(now); current++; }

    void advanceTo(long now) {
        long elapsed = now - boundary;
        if (elapsed < 0) { reset(now); return; }
        long seconds = elapsed / SECOND;
        if (seconds == 0) return;
        if (seconds > buckets.length) {
            Arrays.fill(buckets, 0); Arrays.fill(totals, 0);
            next = 0; count = buckets.length;
        } else {
            for (long i = 0; i < seconds; i++) {
                long value = i == 0 ? current : 0;
                for (int window = 0; window < WINDOWS.length; window++) {
                    if (count >= WINDOWS[window])
                        totals[window] -= buckets[(next - WINDOWS[window] + buckets.length) % buckets.length];
                    totals[window] += value;
                }
                buckets[next] = value;
                next = (next + 1) % buckets.length;
                if (count < buckets.length) count++;
            }
        }
        boundary += seconds * SECOND; current = 0;
    }

    double average(int window) {
        return count == 0 ? 0 : (double)totals[window] / Math.min(count, WINDOWS[window]);
    }
}
