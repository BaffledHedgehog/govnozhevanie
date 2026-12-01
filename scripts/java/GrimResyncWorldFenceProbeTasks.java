package dev.govnoshevanie2;

/** Deferred callbacks used by the console-only Grim resync regression probe. */
public final class GrimResyncWorldFenceProbeTasks {
    private static volatile boolean regionArmed;
    private static volatile boolean lateArmed;
    private static volatile Runnable regionTask;
    private static volatile Runnable lateTask;
    private static volatile int regionDelta = Integer.MIN_VALUE;
    private static volatile int lateDelta = Integer.MIN_VALUE;

    private GrimResyncWorldFenceProbeTasks() { }

    public static void armRegionCapture() { regionArmed = true; regionDelta = Integer.MIN_VALUE; }
    public static void armLateCapture() { lateArmed = true; lateDelta = Integer.MIN_VALUE; }
    public static boolean captureRegion(Runnable task) {
        if (!regionArmed) return false;
        regionArmed = false;
        regionTask = task;
        return true;
    }
    public static boolean captureLate(Runnable task) {
        if (!lateArmed) return false;
        lateArmed = false;
        lateTask = task;
        return true;
    }
    public static boolean hasCapturedRegion() { return regionTask != null; }
    public static boolean hasCapturedLate() { return lateTask != null; }
    public static void releaseRegion() { regionDelta = run(regionTask); regionTask = null; }
    public static void releaseLate() { lateDelta = run(lateTask); lateTask = null; }
    public static int regionReleaseDelta() { return regionDelta; }
    public static int lateReleaseDelta() { return lateDelta; }
    public static void clear() {
        regionArmed = false;
        lateArmed = false;
        regionTask = null;
        lateTask = null;
    }
    private static int run(Runnable task) {
        if (task == null) return Integer.MIN_VALUE;
        int before = GrimResyncWorldFenceProbe.sentCount();
        task.run();
        return GrimResyncWorldFenceProbe.sentCount() - before;
    }
}
