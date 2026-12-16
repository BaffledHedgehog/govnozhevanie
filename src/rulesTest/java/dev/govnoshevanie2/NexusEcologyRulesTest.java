package dev.govnoshevanie2;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class NexusEcologyRulesTest {
    public static void run() {
        var candidates = new ArrayList<String>();
        for (String id : List.of("gv2:lost_engineer", "gv2:rotten_villager", "gv2:phaseleon_zombie",
                "gv2:resonant_creeper", "gv2:crimson_wither_skeleton", "gv2:ronin",
                "gv2:bedrock_zombified_piglin", "gv2:darkst", "gv2:inverman", "gv2:hell_tower",
                "gv2:ronin_clone", "gv2:phantom_dragon", "gv2:dragon_endermite", "gv2:player_corpse",
                "gv2:nexus_special_1", "gv2:nexus_special_2")) candidates.add(id);

        Set<String> reachable = new HashSet<>();
        int twoSlots = 0;
        for (long seed = 0; seed < 2048; seed++) {
            List<String> first = NexusEcologyRules.selectIds(seed * 7919L + 1, candidates);
            require(first.equals(NexusEcologyRules.selectIds(seed * 7919L + 1, candidates)),
                    "world variant subset changed on repeat");
            require(first.size() >= 1 && first.size() <= 13, "world subset outside 1..N variants");
            require(first.stream().noneMatch(id -> id.equals("gv2:player_corpse") || id.startsWith("gv2:nexus_special_")),
                    "corpse/special slot included in base subset");
            reachable.addAll(first);
            require(NexusEcologyRules.slotAvailable(seed, 1), "special slot 1 missing");
            boolean slotTwo = NexusEcologyRules.slotAvailable(seed, 2);
            if (slotTwo) twoSlots++;
            require(slotTwo == NexusEcologyRules.slotAvailable(seed, 2), "special slot 2 changed on repeat");
            require(NexusEcologyRules.withinCaps(0, 0, 0, "gv2:phaseleon_zombie"), "spawn should fit empty caps");
            require(!NexusEcologyRules.withinCaps(NexusEcologyRules.MAX_WORLD_MOBS, 0, 0,
                    "gv2:phaseleon_zombie"), "world cap ignored");
            require(!NexusEcologyRules.withinCaps(0, NexusEcologyRules.MAX_LOCAL_MOBS, 0,
                    "gv2:phaseleon_zombie"), "local cap ignored");
            require(!NexusEcologyRules.withinCaps(0, 0, 1, "gv2:nexus_special_1"), "special slot cap ignored");
        }
        require(reachable.size() == 13, "some base custom mob variants are never selected: " + reachable);
        require(twoSlots > 850 && twoSlots < 1200, "special slot 2 availability not roughly half the worlds");
        require(NexusEcologyRules.TICK_INTERVAL == 200 && NexusEcologyRules.MAX_SPAWNS_PER_INTERVAL == 2
                        && NexusEcologyRules.POSITION_ATTEMPTS == 8,
                "spawn attempts are not bounded");
        require(NexusEcologyRules.MAX_WORLD_MOBS==128&&NexusEcologyRules.MAX_LOCAL_MOBS==32,"loaded entity caps");
        for(String forbidden:List.of("minecraft:player","gv2:player_corpse","minecraft:command_block_minecart","minecraft:mannequin","minecraft:item_display","minecraft:ominous_item_spawner"))
            require(!NexusEntitySpawnRules.allowed(forbidden),"technical entity allowed: "+forbidden);
        require(NexusEntitySpawnRules.cap("minecraft:spawner_minecart",false)==1,"spawner cart cap");
        require(NexusEntitySpawnRules.lifetime("minecraft:arrow",false)>0&&NexusEntitySpawnRules.lifetime("minecraft:oak_boat",false)==0,"transient/persistent lifetimes");
        require(NexusEntitySpawnRules.chance("minecraft:spawner_minecart",false)<NexusEntitySpawnRules.chance("minecraft:minecart",false),"spawner cart rarity");
        require(NexusEntitySpawnRules.chance("minecraft:item_frame",false)<NexusEntitySpawnRules.chance("minecraft:oak_boat",false),"frames must be very rare");
        require(NexusEntitySpawnRules.chance("minecraft:oak_chest_boat",false)<NexusEntitySpawnRules.chance("minecraft:oak_boat",false),"chest boats must be rarer");
        System.out.println("NexusEcologyRulesTest PASS: deterministic 1..N subsets, all variants reachable, spawn caps enforced");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
