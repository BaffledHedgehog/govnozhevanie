package dev.govnoshevanie2;

import java.util.*;

/** Progress cannot depend on preview retries, slot order or donor grouping. */
public final class ArtifactProgressionRulesTest {
    public static void main(String[] args) {
        close(ArtifactProgression.displayedQuality(.1235), .124);
        close(ArtifactProgression.displayedQuality(.0001), 0);
        close(ArtifactProgression.initialValue(0, 0), 0);
        for (long seed = 0; seed < 1000; seed++) {
            double value = ArtifactProgression.initialValue(19, seed);
            require(value >= 19 && value <= 28.5);
            close(value, ArtifactProgression.initialValue(19, seed));
        }
        require(Double.isFinite(ArtifactProgression.initialValue(Double.MAX_VALUE, 0)));
        close(ArtifactProgression.maximum(7), 140);
        require(ArtifactProgression.level(0, 0) == 0);
        close(ArtifactProgression.progress(0, 0), 0);
        require(Double.isFinite(ArtifactProgression.maximum(Double.MAX_VALUE / 2)));
        require(ArtifactProgression.level(Double.MAX_VALUE / 2, Double.MAX_VALUE) == 20);
        require(Double.isFinite(ArtifactProgression.threshold(Double.MAX_VALUE / 2, 10)));
        require(Double.isFinite(ArtifactProgression.progress(Double.MIN_NORMAL, Double.MIN_NORMAL * 10)));
        for (double original : new double[]{.001, 1, 7.31, 123456}) {
            for (int level = 0; level <= 20; level++) {
                double threshold = ArtifactProgression.threshold(original, level);
                require(ArtifactProgression.level(original, threshold) == level);
                if (level > 0) require(ArtifactProgression.level(original, threshold - original * .001) == level - 1);
                close(ArtifactProgression.progress(original, threshold), level / 20d);
            }
            require(ArtifactProgression.level(original, original * 25) == 20);
        }
        var signatures = new ArrayList<>(List.of("a", "b", "b", "c", "d", "e", "f", "g", "h"));
        long seed = ArtifactProgression.craftingSeed(signatures);
        Collections.reverse(signatures);
        require(ArtifactProgression.craftingSeed(signatures) == seed);
        signatures.set(0, "changed");
        require(ArtifactProgression.craftingSeed(signatures) != seed);
        for (int subs = 2; subs <= 4; subs++) {
            for (int level = 1; level <= 20; level++) {
                var previous = ArtifactProgression.multipliers(seed, level - 1, subs);
                var next = ArtifactProgression.multipliers(seed, level, subs);
                require(Arrays.equals(next, ArtifactProgression.multipliers(seed, level, subs)));
                double mainIncrease = next[0] - previous[0];
                require(mainIncrease >= .16 - 1e-10 && mainIncrease <= .24 + 1e-10);
                int beforeCount = ArtifactProgression.substatCount(subs, level - 1);
                int nextCount = ArtifactProgression.substatCount(subs, level);
                int changed = 0;
                for (int i = 1; i <= 4; i++) if (next[i] != previous[i]) {
                    changed++;
                    double increase = next[i] - previous[i];
                    require(increase >= .80 - 1e-10 && increase <= 1.20 + 1e-10);
                }
                if (level % 4 != 0) {
                    require(changed == 0 && beforeCount == nextCount);
                } else if (beforeCount < 4) {
                    require(changed == 0 && nextCount == beforeCount + 1);
                    close(next[nextCount], 1); // Adding a stat never upgrades it in the same milestone.
                } else {
                    require(changed == 1 && nextCount == 4);
                }
            }
            require(ArtifactProgression.substatCount(subs, 0) == subs);
            require(ArtifactProgression.substatCount(subs, 8) == 4);
        }
        for (long rollSeed = 0; rollSeed < 1000; rollSeed++) for (int level = 1; level <= 20; level++) {
            close(ArtifactProgression.multipliers(rollSeed, level, 2)[0],
                    ArtifactProgression.multipliers(rollSeed, level, 4)[0]);
        }
        double mean=0;
        for(long rollSeed=0;rollSeed<4096;rollSeed++){
            var factors=ArtifactProgression.multipliers(rollSeed,20,4);
            require(factors[0]>=4.2-1e-10&&factors[0]<=5.8+1e-10);
            double added=0;for(int i=1;i<5;i++)added+=factors[i]-1;
            require(added>=4-1e-10&&added<=6+1e-10);
            mean+=factors[0]/4096;
        }
        require(mean>4.95&&mean<5.05);
    }
    private static void close(double a, double b) { require(Math.abs(a - b) < 1e-9 * Math.max(1, Math.abs(b))); }
    private static void require(boolean value) { if (!value) throw new AssertionError(); }
}
