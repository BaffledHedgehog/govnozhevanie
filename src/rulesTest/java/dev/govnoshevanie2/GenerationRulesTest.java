package dev.govnoshevanie2;

import java.util.Objects;

public final class GenerationRulesTest {
    public static void main(String[] args) {
        MapScanOrderRulesTest.run();
        MovementRulesTest.run();
        PhaseSoundRulesTest.run();
        ProcessingClockRulesTest.run();
        CopperFlowRulesTest.run();
        TpsHistoryRulesTest.run();
        VoltageHistoryRulesTest.run();
        CrimsonPatternsRulesTest.run();
        int plans = 0;
        for (long seed = -10; seed <= 10; seed++) {
            for (int cx = -48; cx <= 48; cx++) for (int cz = -48; cz <= 48; cz++) {
                var plan = OrePlacementPlan.forChunk(seed, cx, cz);
                require(Objects.equals(plan, OrePlacementPlan.forChunk(seed, cx, cz)), "nondeterministic plan");
                if (plan == null) continue;
                plans++;
                require(plan.size() >= 15 && plan.size() <= 30, "patch size");
                require(plan.initialDepth() >= 0 && plan.initialDepth() <= 5, "initial depth");
                require((plan.x() >> 4) == cx && (plan.z() >> 4) == cz, "wrong chunk at negative coordinates");
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    require(OrePlacementPlan.forChunk(seed, cx + dx, cz + dz) == null, "two deposits within a 3x3 chunk window");
                }
            }
        }
        require(plans > 8000, "unexpectedly sparse plans");
        System.out.println("GenerationRulesTest PASS: 197589 chunk plans, " + plans + " deposits; spacing, bounds, negative coordinates and determinism.");
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
