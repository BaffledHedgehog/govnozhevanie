package dev.govnoshevanie2;

public final class MobDistanceCurveRulesTest {
    private MobDistanceCurveRulesTest() {}

    public static void run() {
        require(MobDistanceCurve.horizontalDistance(0, 0) == 0, "origin distance");
        require(MobDistanceCurve.horizontalDistance(3, 4) == 5, "horizontal distance uses both axes");
        require(MobDistanceCurve.armorChance(3_000) == 0, "no generated armor through 3000");
        require(MobDistanceCurve.armorChance(6_500) == .5f, "armor approaches iron at 10k");
        require(MobDistanceCurve.armorChance(10_000) == 1, "full armor at 10k");
        require(MobDistanceCurve.enchantingTableLevel(3_000) == 0, "no enchanting power at 3k");
        require(MobDistanceCurve.enchantingTableLevel(6_500) == 15, "table power scales toward 30");
        require(MobDistanceCurve.enchantingTableLevel(10_000) == 30, "native level-30 enchanting at 10k");
        require(MobDistanceCurve.enchantLevel(10_000, 4, 0) == 4, "native enchant maximum at iron anchor");
        require(MobDistanceCurve.enchantLevel(20_000, 4, 10_000) == 4, "nearby gear stays at ordinary levels");
        require(MobDistanceCurve.enchantLevel(160_000, 4, 10_000) == 9, "reported 160k case no longer produces thousand-level gear");
        require(MobDistanceCurve.enchantLevel(1_000_000, 4, 10_000) == 37, "million-block gear remains moderate");
        require(MobDistanceCurve.enchantLevel(15_005_000, 4, 0) == 502, "halfway distance yields halfway level");
        for (int maximum : new int[]{1, 3, 4, 5, 10, 1_000, 2_000}) {
            int previous = 0;
            for (int blocks = 0; blocks <= 60_000_000; blocks += 1_000) {
                int level = MobDistanceCurve.enchantLevel(blocks, maximum, 0);
                require(level >= previous && level <= 1_000, "bounded monotone growth across all distances");
                require(level == MobDistanceCurve.enchantLevel(blocks, maximum, 5_000)
                        && level == MobDistanceCurve.enchantLevel(blocks, maximum, 10_000), "saved random roll cannot amplify levels");
                if (blocks >= 30_000_000) require(level == 1_000, "hard cap holds at and beyond world border distance");
                previous = level;
            }
            int base = Math.min(maximum, 1_000);
            for (double fraction : new double[]{0, .1, .25, .5, .75, .9, 1}) {
                double blocks = 10_000 + fraction * 29_990_000;
                int level = MobDistanceCurve.enchantLevel(blocks, maximum, 10_000);
                require(Math.abs(level - (base + fraction * (1_000 - base))) <= .5, "single linear slope, with integer rounding only");
            }
        }
        require(MobDistanceCurve.enchantLevel(Double.NaN, 4, 0) == 4, "invalid legacy distance has safe base level");
        require(MobDistanceCurve.enchantLevel(Double.POSITIVE_INFINITY, 4, 0) == 1_000, "unbounded distance still respects cap");
        System.out.println("MobDistanceCurveRulesTest PASS: linear growth to 1000 at 30M, monotonicity, roll independence and hard cap.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
