package dev.govnoshevanie2;

import java.util.function.DoubleSupplier;

/** Ordinary loot respects each enchantment's maximum; exceptional levels have a declining unbounded tail. */
public final class NexusLootEnchantmentLevels {
    private NexusLootEnchantmentLevels() {}
    public static int sample(DoubleSupplier random, int maximum) {
        if (maximum < 1) throw new IllegalArgumentException("Enchantment maximum must be positive");
        double exceptional = random.getAsDouble();
        if (!(exceptional >= 0 && exceptional < 1)) throw new IllegalArgumentException("Random draw outside [0,1)");
        if (exceptional >= .0001 || maximum == Integer.MAX_VALUE)
            return Math.min(maximum, NexusRarity.count(random, .65));
        double extra = 1 + Math.floor(NexusRarity.sample(random, Math.max(1, maximum * .2), 2));
        return (int) Math.min(Integer.MAX_VALUE, maximum + extra);
    }
}
