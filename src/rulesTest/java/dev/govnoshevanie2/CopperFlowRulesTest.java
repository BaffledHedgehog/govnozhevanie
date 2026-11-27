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
        var shared = new CopperFlow(new int[]{1000000,1,1000000,1000000},
                new int[][]{{0,1},{1,2},{1,3}}, new int[][]{{0}});
        shared.reset(new int[]{25});
        require(shared.reserve(2,1) && shared.available(3,25)==0, "forks share grate throughput");
        System.out.println("CopperFlowRulesTest PASS: grate capacity, parallel paths, bypasses and consumer transactions.");
    }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
