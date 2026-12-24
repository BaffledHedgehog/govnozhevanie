package dev.govnoshevanie2;

import java.util.Objects;

public final class GenerationRulesTest {
    public static void main(String[] args) {
        NexusRarityRulesTest.run();
        NexusLootEnchantmentLevelsTest.run();
        NexusEnchantmentRulesTest.run();
        MapScanOrderRulesTest.run();
        MovementRulesTest.run();
        PhaseSoundRulesTest.run();
        ProcessingClockRulesTest.run();
        DrillWorkRateRulesTest.run();
        CopperFlowRulesTest.run();
        TpsHistoryRulesTest.run();
        VoltageHistoryRulesTest.run();
        CrimsonPatternsRulesTest.run();
        RoninPatternsRulesTest.run();
        MobDistanceCurveRulesTest.run();
        WorldDecayRulesTest.run();
        MeteorCraterRulesTest.run();
        NetherRoofTerrainRulesTest.run();
        WorldDecayStructuresTest.run();
        NexusTerrainRulesTest.run();
        NexusProjectGeometryRulesTest.run();
        NexusAtlasRulesTest.run();
        NexusCaveDecorationRulesTest.run();
        NexusCaveShapeRulesTest.run();
        NexusGeologyRulesTest.run();
        NexusSpecialMobsRulesTest.run();
        NexusEcologyRulesTest.run();
        NexusSpawnPoolRulesTest.run();
        NexusSourceSelectionRulesTest.run();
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
        int unreachableAttempts = 0, rareUnreachableAttempts = 0;
        for (long seed = -10; seed <= 10; seed++) {
            for (int cx = -12; cx <= 12; cx++) for (int cz = -12; cz <= 12; cz++) {
                for (int attempt = 0; attempt < OrePlacementPlan.UNREACHABLE_ATTEMPTS; attempt++) {
                    var plan = OrePlacementPlan.forUnreachableChunk(seed, cx, cz, attempt, -64, 192);
                    require(Objects.equals(plan, OrePlacementPlan.forUnreachableChunk(seed, cx, cz, attempt, -64, 192)),
                            "nondeterministic unreachable attempt");
                    require(plan.y() >= -64 && plan.y() <= 192, "unreachable attempt outside uniform Y range");
                    require((plan.x() >> 4) == cx && (plan.z() >> 4) == cz,
                            "unreachable attempt escaped its chunk at negative coordinates");
                    require((plan.x() & 15) >= 2 && (plan.x() & 15) <= 13
                                    && (plan.z() & 15) >= 2 && (plan.z() & 15) <= 13,
                            "unreachable attempt lacks its chunk-edge margin");
                    require(plan.size() == 1 || plan.size() == 2, "unreachable patch size");
                    if (OrePlacementPlan.keepUnreachableAttempt(plan.growthSeed())) rareUnreachableAttempts++;
                    unreachableAttempts++;
                }
            }
        }
        require(unreachableAttempts == 21 * 25 * 25 * OrePlacementPlan.UNREACHABLE_ATTEMPTS,
                "unreachable attempt count");
        require(OrePlacementPlan.UNREACHABLE_RARITY == 40
                        && Math.abs(rareUnreachableAttempts * 40.0 / unreachableAttempts - 1) < .05,
                "unreachable attempts must be forty times rarer across independent chunk plans");
        System.out.println("GenerationRulesTest PASS: 197589 chunk plans, " + plans
                + " deposits; " + unreachableAttempts
                + " unreachable attempts, spacing, bounds, negative coordinates and determinism.");
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
