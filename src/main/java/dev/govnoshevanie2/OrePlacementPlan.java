package dev.govnoshevanie2;

import java.util.Random;

/** Pure deterministic placement rules, shared by generation and its regression checks. */
public record OrePlacementPlan(int x, int z, int initialDepth, int size, long growthSeed) {
    public static OrePlacementPlan forChunk(long worldSeed, int chunkX, int chunkZ) {
        if (Math.floorMod(chunkX, 3) != 1 || Math.floorMod(chunkZ, 3) != 1) return null;
        int cellX = Math.floorDiv(chunkX, 3), cellZ = Math.floorDiv(chunkZ, 3);
        var random = new Random(mix(worldSeed ^ (cellX * 341873128712L) ^ (cellZ * 132897987541L)));
        if (!random.nextBoolean()) return null;
        return new OrePlacementPlan(chunkX * 16 + 4 + random.nextInt(8), chunkZ * 16 + 4 + random.nextInt(8),
                random.nextInt(6), 15 + random.nextInt(16), random.nextLong());
    }
    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
