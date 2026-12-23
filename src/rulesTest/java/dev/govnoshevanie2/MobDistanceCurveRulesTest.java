package dev.govnoshevanie2;

public final class MobDistanceCurveRulesTest {
    private MobDistanceCurveRulesTest() {}

    public static void run() {
        require(MobDistanceCurve.horizontalDistance(0, 0) == 0, "origin distance");
        require(MobDistanceCurve.horizontalDistance(3, 4) == 5, "horizontal distance uses both axes");
        require(MobDistanceCurve.armorDistance(20_000)==10_000&&MobDistanceCurve.armorMaterialProgress(MobDistanceCurve.armorDistance(13_000))==.5f,"armor material progression takes twice the distance");
        require(MobDistanceCurve.armorSpreadTier(4,.05f)==2&&MobDistanceCurve.armorSpreadTier(4,.2f)==3&&MobDistanceCurve.armorSpreadTier(4,.5f)==4&&MobDistanceCurve.armorSpreadTier(4,.995f)==5,"wide mob-level armor distribution");
        require(MobDistanceCurve.armorPieceTier(3,.05f)==1&&MobDistanceCurve.armorPieceTier(3,.2f)==2&&MobDistanceCurve.armorPieceTier(3,.6f)==3&&MobDistanceCurve.armorPieceTier(3,.95f)==4,"independent mixed-set piece tiers");
        int rare=0;for(int roll=0;roll<=10_000;roll++)if(MobDistanceCurve.rareOverenchant(roll))rare++;
        require(rare==1,"near-origin overenchant chance is exactly one in10001 mobs");
        require(MobDistanceCurve.armorChance(0)==0&&MobDistanceCurve.armorChance(500)==.01f,"one percent armor chance per500 blocks");
        require(MobDistanceCurve.armorChance(10_000)==.2f&&MobDistanceCurve.armorChance(25_000)==.5f&&MobDistanceCurve.armorChance(50_000)==1,"linear armor chance reaches100percent at50k");
        require(!MobDistanceCurve.allowOverenchant(10_000,9000)&&MobDistanceCurve.allowOverenchant(0,10000)&&MobDistanceCurve.allowOverenchant(100_000,0),"very rare nearby overenchants grow towards distant worlds");
        require(MobDistanceCurve.enchantingTableLevel(3_000) == 0, "no enchanting power at 3k");
        require(MobDistanceCurve.enchantingTableLevel(6_500) == 15, "table power scales toward 30");
        require(MobDistanceCurve.enchantingTableLevel(10_000) == 30, "native level-30 enchanting at 10k");
        require(MobDistanceCurve.enchantLevel(10_000, 4, 0) == 4, "native enchant maximum at iron anchor");
        require(MobDistanceCurve.enchantLevel(20_000, 4, 10_000) == 6, "old 20k progression retained");
        require(MobDistanceCurve.enchantLevel(50_000, 4, 0) == 9 && MobDistanceCurve.enchantLevel(50_000, 4, 10_000) == 12, "old 50k range retained");
        require(MobDistanceCurve.enchantLevel(100_000, 4, 0) == 20 && MobDistanceCurve.enchantLevel(100_000, 4, 10_000) == 30, "old 100k range retained");
        require(MobDistanceCurve.enchantLevel(160_000, 4, 10_000) == 32, "160k no longer produces thousand-level gear");
        require(MobDistanceCurve.enchantLevel(1_000_000, 4, 5_000) == 54, "million-block average stays moderate");
        for (int maximum : new int[]{1, 3, 4, 5, 10}) {
          for (int roll : new int[]{0, 5_000, 10_000}) {
            int previous = 0;
            for (int blocks = 0; blocks <= 60_000_000; blocks += 1_000) {
                int level = MobDistanceCurve.enchantLevel(blocks, maximum, roll);
                require(level >= previous && level <= 1_000, "bounded monotone growth across all distances");
                if (blocks <= 100_000) require(level == MobDistanceCurve.legacyLevel(blocks, maximum, roll), "early curve preserved exactly");
                if (blocks >= 100_000) require(MobDistanceCurve.enchantLevel(blocks, maximum, 10_000)
                        - MobDistanceCurve.enchantLevel(blocks, maximum, 0) <= 10, "random spread cannot explode beyond 100k");
                if (blocks >= 30_000_000) require(level == 1_000, "hard cap holds at and beyond world border distance");
                previous = level;
            }
            int base = MobDistanceCurve.legacyLevel(100_000, maximum, roll);
            for (double fraction : new double[]{0, .1, .25, .5, .75, .9, 1}) {
                double blocks = 100_000 + fraction * 29_900_000;
                int level = MobDistanceCurve.enchantLevel(blocks, maximum, roll);
                require(Math.abs(level - (base + fraction * (1_000 - base))) <= .5, "single linear slope, with integer rounding only");
            }
          }
        }
        require(MobDistanceCurve.enchantLevel(Double.NaN, 4, 0) == 4, "invalid legacy distance has safe base level");
        require(MobDistanceCurve.enchantLevel(Double.POSITIVE_INFINITY, 4, 0) == 1_000, "unbounded distance still respects cap");
        System.out.println("MobDistanceCurveRulesTest PASS: original progression through 100k, linear tail to 1000 at 30M, monotonicity and bounded spread.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
