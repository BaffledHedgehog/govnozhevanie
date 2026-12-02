package dev.govnoshevanie2;

import java.util.Random;

/** Pure deterministic placement rules, shared by generation and its regression checks. */
public record OrePlacementPlan(int x, int z, int initialDepth, int size, long growthSeed) {
    public static final int UNREACHABLE_ATTEMPTS = 20;
    public static final int UNREACHABLE_RARITY = 40;

    public record UnreachableAttempt(int x, int y, int z, int size, long growthSeed) {}

    public static boolean keepUnreachableAttempt(long growthSeed) {
        return Math.floorMod(mix(growthSeed ^ 0x726172697479L), UNREACHABLE_RARITY) == 0;
    }

    public static OrePlacementPlan forChunk(long worldSeed, int chunkX, int chunkZ) {
        if (Math.floorMod(chunkX, 3) != 1 || Math.floorMod(chunkZ, 3) != 1) return null;
        int cellX = Math.floorDiv(chunkX, 3), cellZ = Math.floorDiv(chunkZ, 3);
        var random = new Random(mix(worldSeed ^ (cellX * 341873128712L) ^ (cellZ * 132897987541L)));
        if (!random.nextBoolean()) return null;
        return new OrePlacementPlan(chunkX * 16 + 4 + random.nextInt(8), chunkZ * 16 + 4 + random.nextInt(8),
                random.nextInt(6), 15 + random.nextInt(16), random.nextLong());
    }
    public static UnreachableAttempt forUnreachableChunk(long worldSeed, int chunkX, int chunkZ, int attempt,
                                                         int minY, int maxSurfaceY) {
        if (attempt < 0 || attempt >= UNREACHABLE_ATTEMPTS) throw new IllegalArgumentException("attempt");
        if (maxSurfaceY < minY) throw new IllegalArgumentException("maxSurfaceY");
        var random = new Random(mix(worldSeed ^ (chunkX * 341873128712L) ^ (chunkZ * 132897987541L)
                ^ 0x756e726561636861L ^ (attempt * 0x9e3779b97f4a7c15L)));
        int x = chunkX * 16 + 2 + random.nextInt(12);
        int z = chunkZ * 16 + 2 + random.nextInt(12);
        int y = minY + random.nextInt(maxSurfaceY - minY + 1);
        return new UnreachableAttempt(x, y, z, 1 + random.nextInt(2), random.nextLong());
    }
    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
