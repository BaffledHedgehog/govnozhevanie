package dev.govnoshevanie2;

import java.util.List;
import java.util.SplittableRandom;

/** Registry-independent deterministic choices for Nexus special variants. */
public final class NexusSpecialMobRules {
    public static final List<String> SPECIES = List.of("zombie", "skeleton", "spider", "husk", "stray",
            "drowned", "piglin", "blaze", "witch");

    public record Multipliers(double health, double damage, double speed, double scale) {}

    private NexusSpecialMobRules() {}

    public static boolean slotAvailable(long seed, int slot) {
        if (slot == 1) return true;
        if (slot != 2) return false;
        return (mix(seed ^ 0x4e45585553535032L) & 1L) == 0L;
    }

    public static int speciesIndex(long seed, int slot) {
        if (slot < 1 || slot > 2 || !slotAvailable(seed, slot))
            throw new IllegalArgumentException("Unavailable Nexus special mob slot " + slot);
        return summonSpeciesIndex(seed, slot);
    }

    /** Manual summon aliases remain valid even when natural ecology omits slot 2. */
    public static int summonSpeciesIndex(long seed, int slot) {
        return summonSpeciesIndex(seed, slot, SPECIES.size());
    }

    /** Sorted runtime catalog indices; the old nine-entry overload remains a legacy API. */
    public static int summonSpeciesIndex(long seed, int slot, int size) {
        if (slot != 1 && slot != 2) throw new IllegalArgumentException("Special mob slot must be 1 or 2");
        if (size < 2) throw new IllegalArgumentException("Special mob catalog requires two species");
        int first = Math.floorMod(mix(seed ^ 0x4e45585553535031L), size);
        return slot == 1 ? first
                : (first + 1 + Math.floorMod(mix(seed ^ 0x4e45585553535032L), size - 1)) % size;
    }

    public static Multipliers multipliers(long seed, int slot) {
        if (slot != 1 && slot != 2) throw new IllegalArgumentException("Special mob slot must be 1 or 2");
        SplittableRandom random = new SplittableRandom(mix(seed ^ (0x4e45585553535000L + slot)));
        return new Multipliers(random.nextDouble(1.5, 3.0000001), random.nextDouble(1.25, 2.0000001),
                random.nextDouble(.85, 1.2000001), random.nextDouble(1.1, 1.3500001));
    }

    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
