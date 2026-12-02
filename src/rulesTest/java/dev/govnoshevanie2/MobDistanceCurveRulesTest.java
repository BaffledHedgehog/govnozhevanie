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
        require(MobDistanceCurve.enchantLevel(50_000, 4, 0) == 9, "five extra levels at netherite anchor");
        require(MobDistanceCurve.enchantLevel(50_000, 4, 10_000) == 12, "eight extra levels at 50k");
        require(MobDistanceCurve.enchantLevel(100_000, 4, 0) == 20, "20 levels at 100k");
        require(MobDistanceCurve.enchantLevel(100_000, 4, 10_000) == 30, "30 levels at 100k");
        require(MobDistanceCurve.enchantLevel(1_000_000, 4, 0) == 1_000, "thousand-level 1M anchor");
        require(MobDistanceCurve.enchantLevel(1_000_000, 4, 10_000) == 20_000, "tens-of-thousands 1M anchor");
        for (int roll : new int[]{0, 5_000, 10_000}) {
            int before50 = MobDistanceCurve.enchantLevel(49_999, 4, roll);
            int at50 = MobDistanceCurve.enchantLevel(50_000, 4, roll);
            int after50 = MobDistanceCurve.enchantLevel(50_001, 4, roll);
            int before100 = MobDistanceCurve.enchantLevel(99_999, 4, roll);
            int at100 = MobDistanceCurve.enchantLevel(100_000, 4, roll);
            int after100 = MobDistanceCurve.enchantLevel(100_001, 4, roll);
            int before1m = MobDistanceCurve.enchantLevel(999_999, 4, roll);
            int at1m = MobDistanceCurve.enchantLevel(1_000_000, 4, roll);
            int after1m = MobDistanceCurve.enchantLevel(1_000_001, 4, roll);
            require(before50 <= at50 && at50 <= after50, "50k continuity and monotonicity");
            require(before100 <= at100 && at100 <= after100, "100k continuity and monotonicity");
            require(before1m <= at1m && at1m <= after1m, "1M continuity and monotonicity");
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
