package dev.govnoshevanie2;

public final class WorldDecayStructuresTest {
    public static void run() {
        require(WorldDecayStructureRules.frequencyFactor(0) == 1.0, "spawn retains vanilla structure frequency");
        require(close(WorldDecayStructureRules.frequencyFactor(100_000), 1.5), "frequency scales by 1.5 per 100k");
        require(close(WorldDecayStructureRules.frequencyFactor(1_000_000), Math.pow(1.5, 10)),
                "frequency compounds continuously over distance");
        require(close(WorldDecayStructureRules.frequencyFactor(33_333), Math.pow(1.5, .33333)),
                "frequency has no 100k distance bands");
        require(WorldDecayStructureRules.effectiveFrequency(.01, 2) == .02,
                "sub-one native placement frequency scales without adding geometry");
        require(WorldDecayStructureRules.effectiveFrequency(.01, 200) == 1.0
                        && WorldDecayStructureRules.geometryFactor(.01, 200) == 2.0,
                "native frequency reaches one before geometric density increases");
        double previous = 1.0;
        for (int distance = 1; distance <= 2_000_000; distance += 997) {
            double current = WorldDecayStructureRules.frequencyFactor(distance);
            require(Double.isFinite(current) && current > previous, "finite monotone frequency curve");
            previous = current;
        }
        require(WorldDecayStructureRules.frequencyFactor(Double.POSITIVE_INFINITY) == Math.exp(40),
                "frequency computation has a finite exponential bound");
        int selected = 0;
        double p = WorldDecayStructureRules.extraCellProbability(2.5, 4);
        for (int gridX = -10; gridX < 10; gridX++) for (int gridZ = -5; gridZ < 5; gridZ++) {
            for (int subX = 0; subX < 2; subX++) for (int subZ = 0; subZ < 2; subZ++) {
                if (subX == 0 && subZ == 0) continue;
                if (WorldDecayStructureRules.selectsExtraCell(918273, 743, gridX, gridZ, subX, subZ, p)) selected++;
            }
        }
        require(selected >= 220 && selected <= 380, "200 cells produce deterministic 2.5x candidate density");
        int repeated = 0;
        for (int gridX = -10; gridX < 10; gridX++) for (int gridZ = -5; gridZ < 5; gridZ++) {
            for (int subX = 0; subX < 2; subX++) for (int subZ = 0; subZ < 2; subZ++) {
                if (subX == 0 && subZ == 0) continue;
                if (WorldDecayStructureRules.selectsExtraCell(918273, 743, gridX, gridZ, subX, subZ, p)) repeated++;
            }
        }
        require(selected == repeated, "candidate selection is stable for generation and locate");
        System.out.println("WorldDecayStructuresTest PASS: continuous 1.5x/100k structure frequency curve.");
    }

    private static boolean close(double actual, double expected) {
        return Math.abs(actual - expected) <= Math.max(1.0, Math.abs(expected)) * 1.0e-12;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
