package dev.govnoshevanie2;

import java.util.HashSet;
import java.util.Set;

public final class NexusSpecialMobsRulesTest {
    public static void run() {
        int oneSlot = 0;
        int twoSlots = 0;
        Set<String> seen = new HashSet<>();
        for (long seed = -1000; seed <= 1000; seed++) {
            require(NexusSpecialMobRules.slotAvailable(seed, 1), "special slot 1 must always exist");
            require(!NexusSpecialMobRules.slotAvailable(seed, 0) && !NexusSpecialMobRules.slotAvailable(seed, 3),
                    "only slots 1 and 2 are valid");
            String first = NexusSpecialMobRules.SPECIES.get(NexusSpecialMobRules.speciesIndex(seed, 1));
            require(first.equals(NexusSpecialMobRules.SPECIES.get(NexusSpecialMobRules.speciesIndex(seed, 1))),
                    "slot 1 changed on repeat");
            seen.add(first);
            checkMultipliers(seed, 1);
            if (NexusSpecialMobRules.slotAvailable(seed, 2)) {
                twoSlots++;
                String second = NexusSpecialMobRules.SPECIES.get(NexusSpecialMobRules.speciesIndex(seed, 2));
                require(!first.equals(second), "two-slot world selected the same species twice");
                require(second.equals(NexusSpecialMobRules.SPECIES.get(NexusSpecialMobRules.speciesIndex(seed, 2))),
                        "slot 2 changed on repeat");
                seen.add(second);
                checkMultipliers(seed, 2);
            } else {
                oneSlot++;
                require(NexusSpecialMobRules.summonSpeciesIndex(seed, 2) >= 0,
                        "manual slot-2 summon must remain defined in one-slot worlds");
            }
        }
        require(oneSlot > 850 && oneSlot < 1150, "one-slot worlds are not balanced: " + oneSlot);
        require(twoSlots > 850 && twoSlots < 1150, "two-slot worlds are not balanced: " + twoSlots);
        require(seen.size() == NexusSpecialMobRules.SPECIES.size(), "some special species are unreachable: " + seen);
        for (int size : new int[]{2, 9, 100, 250}) {
            Set<Integer> catalogSeen = new HashSet<>();
            for (long seed = 0; seed < 10000; seed++) {
                int first = NexusSpecialMobRules.summonSpeciesIndex(seed, 1, size);
                int second = NexusSpecialMobRules.summonSpeciesIndex(seed, 2, size);
                require(first >= 0 && first < size && second >= 0 && second < size && first != second,
                        "runtime catalog selection outside range or duplicate");
                catalogSeen.add(first); catalogSeen.add(second);
            }
            require(catalogSeen.size() == size, "expanded catalog has unreachable species");
        }
        System.out.println("NexusSpecialMobsRulesTest PASS: deterministic one/two-slot assignment, distinct species, all choices reachable");
    }

    private static void checkMultipliers(long seed, int slot) {
        var m = NexusSpecialMobRules.multipliers(seed, slot);
        require(m.equals(NexusSpecialMobRules.multipliers(seed, slot)), "stat multipliers changed on repeat");
        require(m.health() >= 1.5 && m.health() <= 3.0 && m.damage() >= 1.25 && m.damage() <= 2.0
                        && m.speed() >= .85 && m.speed() <= 1.2 && m.scale() >= 1.1 && m.scale() <= 1.35,
                "special mob stat multiplier outside bounded range");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
