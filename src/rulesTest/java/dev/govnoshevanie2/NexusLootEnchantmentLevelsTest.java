package dev.govnoshevanie2;

import java.util.SplittableRandom;
import java.util.function.DoubleSupplier;

public final class NexusLootEnchantmentLevelsTest {
    public static void run() {
        var random = new SplittableRandom(0x10_07_EAC4L);
        int rare = 0;
        for (int i = 0; i < 200000; i++) {
            int level = NexusLootEnchantmentLevels.sample(random::nextDouble, 4);
            require(level >= 1, "nonpositive loot enchantment level");
            if (level > 4) rare++;
        }
        require(rare >= 5 && rare <= 45, "exceptional loot levels must occur about once per10000: " + rare);
        require(NexusLootEnchantmentLevels.sample(sequence(.5, .99), 1) == 1, "ordinary one-level enchantment exceeded maximum");
        int modest = NexusLootEnchantmentLevels.sample(sequence(0, .5), 4);
        int high = NexusLootEnchantmentLevels.sample(sequence(0, 0, 0, .5), 4);
        require(modest > 4 && high > 1000 && high > modest, "exceptional level tail is capped or does not decline with rarity");
        require(NexusLootEnchantmentLevels.sample(sequence(0, 0, 0, 0, 0, 0, .5), 4) == Integer.MAX_VALUE,
                "exceptional levels lost native integer saturation");
        System.out.println("NexusLootEnchantmentLevelsTest PASS: per-enchantment maxima, rare declining unbounded excess, int representation");
    }
    private static DoubleSupplier sequence(double... values) {
        int[] index = {0};
        return () -> values[Math.min(index[0]++, values.length - 1)];
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
