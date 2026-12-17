package dev.govnoshevanie2;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** Registry-independent, seed-stable Nexus custom-mob pool and bounded-spawn rules. */
public final class NexusEcologyRules {
    public static final int TICK_INTERVAL = 200;
    public static final int MAX_WORLD_MOBS = 128;
    public static final int MAX_LOCAL_MOBS = 32;
    // Leave room for physical objects/projectiles even after long-lived mobs fill their allowance.
    public static final int MAX_WORLD_LIVING_MOBS = 96;
    public static final int MAX_LOCAL_LIVING_MOBS = 24;
    public static final int MAX_SPAWNS_PER_INTERVAL = 2;
    public static final int POSITION_ATTEMPTS = 8;

    private NexusEcologyRules() {}

    public static boolean slotAvailable(long seed, int slot) {
        return NexusSpecialMobRules.slotAvailable(seed, slot);
    }

    /** Chooses a seed-stable subset; special species are appended by the runtime. */
    public static List<String> selectIds(long worldSeed, List<String> candidates) {
        var sorted = candidates.stream().filter(id -> !id.equals("gv2:player_corpse")
                        && !id.equals("gv2:nexus_special_1") && !id.equals("gv2:nexus_special_2"))
                .distinct().sorted().toList();
        if (sorted.isEmpty()) return List.of();
        var random = new SplittableRandom(worldSeed ^ 0x4e4558555345434fL);
        int count = Math.min(sorted.size(), 1 + random.nextInt(sorted.size()));
        var shuffled = new ArrayList<>(sorted);
        for (int i = 0; i < count; i++) {
            int j = i + random.nextInt(shuffled.size() - i);
            var swap = shuffled.get(i);
            shuffled.set(i, shuffled.get(j));
            shuffled.set(j, swap);
        }
        return List.copyOf(shuffled.subList(0, count));
    }

    public static int variantCap(String id) {
        return id.equals("gv2:nexus_special_1") || id.equals("gv2:nexus_special_2")
                || id.equals("gv2:phantom_dragon") ? 1 : 3;
    }

    public static boolean withinCaps(int worldCount, int localCount, int variantCount, String id) {
        return worldCount < MAX_WORLD_MOBS && localCount < MAX_LOCAL_MOBS
                && variantCount < variantCap(id);
    }
}
