package dev.govnoshevanie2;

/** Arithmetic for elapsed-world-time processing; callers handle persistence and machine state. */
public final class ProcessingClock {
    private ProcessingClock() {}

    /**
     * Returns missing ticks before the current tick. The caller should catch up this many ticks,
     * then let the machine perform its ordinary current-tick work.
     */
    public static long elapsed(long now, long previous) {
        if (previous < 0 || now <= previous) return 0;
        long difference = now - previous;
        return difference > 1 ? difference - 1 : 0;
    }

    /** Returns the number of complete periodic intervals since {@code cursor}. */
    public static long due(long now, long cursor, long period) {
        if (cursor < 0 || period <= 0 || now <= cursor) return 0;
        return (now - cursor) / period;
    }

    /** Productive furnace ticks before fuel exhaustion or the next craft boundary. */
    public static long furnaceActiveTicks(long availableTicks, long burnTicksRemaining,
                                          long cookingProgress, long cookingTime) {
        if (availableTicks <= 0 || burnTicksRemaining <= 1) return 0;
        long toCompletion = cookingProgress >= cookingTime ? 1 : cookingTime - cookingProgress;
        return Math.min(availableTicks, Math.min(burnTicksRemaining - 1, toCompletion));
    }

    /** Applies the vanilla two-point-per-tick cooling rule without multiplying a large gap. */
    public static int coolProgress(long ticks, int progress, int maximum) {
        int limit = Math.max(0, maximum);
        if (ticks <= 0) return Math.max(0, Math.min(progress, limit));
        if (progress <= 0) return 0;
        if (ticks >= ((long)progress + 1L) / 2L) return 0;
        return (int)Math.min(limit, progress - 2L * ticks);
    }
}
