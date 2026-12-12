package dev.govnoshevanie2;

final class CopperFlowRulesTest {
    public static void main(String[] args) { run(); }
    static void run() {
        var serial = new CopperFlow(new int[]{1000000, 1, 1000000}, new int[][]{{0,1},{1,2}}, new int[][]{{0}});
        serial.reset(new int[]{1000});
        require(serial.available(0, 1000) == 1000, "upstream voltage");
        require(serial.available(2, 1000) == 1, "single grate limits downstream to one");
        require(!serial.reserve(2, 50) && serial.available(0, 1000) == 1000, "failed core reservation returns energy");
        var parallel = new CopperFlow(new int[]{1000000, 1, 1, 1000000},
                new int[][]{{0,1},{1,3},{0,2},{2,3}}, new int[][]{{0}});
        parallel.reset(new int[]{1000});
        require(parallel.available(3, 1000) == 2, "parallel grates each pass one");
        var bypass = new CopperFlow(new int[]{1000000,1,1000000}, new int[][]{{0,1},{1,2},{0,2}}, new int[][]{{0}});
        bypass.reset(new int[]{1000});
        require(bypass.reserve(2, 50), "unlimited bypass can feed core");
        require(bypass.available(0, 1000) == 950, "core consumes source energy");
        bypass.cancel();
        require(bypass.available(0, 1000) == 1000, "idle core reservation rolls back");
        var remote = new CopperFlow(new int[]{1000000, 1000000}, new int[][]{{0,1}}, new int[][]{{0}}, new int[]{0}, 1);
        remote.reset(new int[]{100});
        require(remote.reserve(0, 20) && !remote.bridgeUsed(0), "same-side consumer does not activate laser loss");
        remote.reset(new int[]{100});
        require(remote.reserve(1, 20) && remote.bridgeUsed(0), "committed cross-link consumer activates laser loss");
        remote.reset(new int[]{3});
        require(remote.reserve(1, 2) && remote.bridgeUsed(0) && remote.available(0, 3) == 1,
                "loss sink can reserve only remaining affordable flow");
        long fractional = 0;
        for (int tick = 0; tick < 7; tick++) {
            long step = LaserLossRules.step(2, fractional);
            require((step >>> 20) == 0, "diagonal distance remains fractional before one full energy");
            fractional = step & LaserLossRules.FRACTION_MASK;
        }
        long afterReload = LaserLossRules.step(2, fractional);
        require((afterReload >>> 20) == 1, "fractional diagonal loss survives saved remainder");
        fractional = afterReload & LaserLossRules.FRACTION_MASK;
        long nextTick = LaserLossRules.step(2, fractional);
        require((nextTick >>> 20) == 0, "unaffordable whole loss is not carried as debt");
        var shared = new CopperFlow(new int[]{1000000,1,1000000,1000000},
                new int[][]{{0,1},{1,2},{1,3}}, new int[][]{{0}});
        shared.reset(new int[]{25});
        require(shared.reserve(2,1) && shared.available(3,25)==0, "forks share grate throughput");
        System.out.println("CopperFlowRulesTest PASS: grate capacity, parallel paths, bypasses and consumer transactions.");
    }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
