package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;

import java.util.ArrayList;
import java.util.List;

/** Lazy deterministic outer rings for concentric placements, preserving the native inner ring list. */
public final class NexusStrongholds {
    private static final double TAU = Math.PI * 2.0;
    private static final int BIOME_SEARCH_BLOCKS = 112;
    private static final int WORLD_EDGE_BLOCKS = 29_999_984;
    private static final int RING_CENTER_BLOCK = 8;

    private NexusStrongholds() {}

    /** Tests at most five radial bands and three angular slots per band. */
    public static boolean containsOuterCandidate(ChunkGeneratorStructureState state,
                                                  ConcentricRingsStructurePlacement placement,
                                                  int chunkX, int chunkZ) {
        if (placement.distance() <= 0 || placement.count() <= 0) return false;
        if (Math.abs((long) chunkX * 16L + 8L) > WORLD_EDGE_BLOCKS
                || Math.abs((long) chunkZ * 16L + 8L) > WORLD_EDGE_BLOCKS) return false;
        WorldDecayStructures.Context context = ((WorldDecayStructures.StateData) state).gv2$context();
        if (context == null || !context.enabled()) return false;
        int originX = RING_CENTER_BLOCK;
        int originZ = RING_CENTER_BLOCK;
        double dx = (chunkX * 16.0 + 8.0) - originX;
        double dz = (chunkZ * 16.0 + 8.0) - originZ;
        double radiusChunks = Math.hypot(dx, dz) / 16.0;
        int ring = estimateRing(radiusChunks, placement.distance());
        int firstOuterRing = firstOuterRing(state, placement);
        if (ring < firstOuterRing) return false;
        double angle = Math.atan2(dz, dx);
        if (angle < 0.0) angle += TAU;
        for (int r = Math.max(firstOuterRing, ring - 2); r <= ring + 2; r++) {
            int slots = slotsInRing(state, placement, r);
            double offset = ringAngle(state, placement, r);
            int nearest = (int) Math.round((angle - offset) * slots / TAU);
            for (int delta = -1; delta <= 1; delta++) {
                ChunkPos candidate = outerCandidateNear(state, placement, r,
                        Math.floorMod(nearest + delta, slots), chunkX, chunkZ);
                if (candidate != null && candidate.x() == chunkX && candidate.z() == chunkZ) return true;
            }
        }
        return false;
    }

    /** Adds only candidates in a small radial/angular neighborhood to the bounded native list. */
    public static List<ChunkPos> candidatesNear(ChunkGeneratorStructureState state,
                                                 ConcentricRingsStructurePlacement placement,
                                                 BlockPos from, List<ChunkPos> vanilla) {
        if (placement.distance() <= 0 || placement.count() <= 0) return vanilla;
        WorldDecayStructures.Context context = ((WorldDecayStructures.StateData) state).gv2$context();
        if (context == null || !context.enabled()) return vanilla;
        int originX = RING_CENTER_BLOCK;
        int originZ = RING_CENTER_BLOCK;
        double dx = from.getX() - originX;
        double dz = from.getZ() - originZ;
        double radiusChunks = Math.hypot(dx, dz) / 16.0;
        int ring = estimateRing(radiusChunks, placement.distance());
        int firstOuterRing = firstOuterRing(state, placement);
        List<ChunkPos> result = new ArrayList<>(vanilla.size() + 15);
        result.addAll(vanilla);
        double angle = Math.atan2(dz, dx);
        if (angle < 0.0) angle += TAU;
        for (int r = Math.max(firstOuterRing, ring - 2); r <= ring + 2; r++) {
            int slots = slotsInRing(state, placement, r);
            double offset = ringAngle(state, placement, r);
            int nearest = (int) Math.round((angle - offset) * slots / TAU);
            for (int delta = -1; delta <= 1; delta++) {
                ChunkPos candidate = outerCandidate(state, placement, r, Math.floorMod(nearest + delta, slots));
                if (candidate != null && !result.contains(candidate)) result.add(candidate);
            }
        }
        return List.copyOf(result);
    }

    private static int estimateRing(double radiusChunks, int distance) {
        if (distance <= 0) return 0;
        double value = (radiusChunks / distance - 4.0) / 6.0;
        if (value <= 0.0) return 0;
        return value >= Integer.MAX_VALUE - 4.0 ? Integer.MAX_VALUE - 4 : (int) Math.floor(value);
    }

    /** Finds the first unused ring by advancing native ring groups, not individual positions. */
    private static int firstOuterRing(ChunkGeneratorStructureState state,
                                     ConcentricRingsStructurePlacement placement) {
        if (placement.count() <= 0) return Integer.MAX_VALUE - 4;
        if (state.getRingPositionsFor(placement) == null) return Integer.MAX_VALUE - 4;
        int remaining = placement.count();
        int spread = Math.max(1, placement.spread());
        int ring = 0;
        while (remaining > 0) {
            remaining -= Math.min(spread, remaining);
            if (remaining > 0) {
                ring++;
                spread += 2 * spread / (ring + 1);
            }
        }
        // Keep a second-band buffer when biome searches can cross a tight ring spacing.
        return ring + (placement.distance() >= 3 ? 1 : 2);
    }

    private static int slotsInRing(ChunkGeneratorStructureState state,
                                   ConcentricRingsStructurePlacement placement, int ring) {
        double radius = placement.distance() * (4.0 + 6.0 * ring);
        double base = Math.max(1.0, TAU * radius / (6.0 * placement.distance()));
        double factor = WorldDecayStructureRules.geometryFactor(
                ((WorldDecayStructures.PlacementAccess) placement).gv2$frequency(),
                WorldDecayStructures.ringFrequencyFactor(radius * 16.0));
        // A fixed radial curve prevents density from thinning past 30,000 blocks.
        double requested = base * factor;
        long seed = ringSeed(state, placement, ring);
        int whole = (int) Math.min(Integer.MAX_VALUE / 4.0, Math.floor(requested));
        if (unit(seed) < requested - whole) whole++;
        return Math.max(1, whole);
    }

    private static double ringAngle(ChunkGeneratorStructureState state,
                                    ConcentricRingsStructurePlacement placement, int ring) {
        return unit(ringSeed(state, placement, ring) ^ 0x6a09e667f3bcc909L) * TAU;
    }

    private static ChunkPos outerCandidate(ChunkGeneratorStructureState state,
                                           ConcentricRingsStructurePlacement placement,
                                           int ring, int slot) {
        CandidateSeed candidate = candidateSeed(state, placement, ring, slot);
        return candidate == null ? null : resolveCandidate(state, placement, candidate);
    }

    private static ChunkPos outerCandidateNear(ChunkGeneratorStructureState state,
                                               ConcentricRingsStructurePlacement placement,
                                               int ring, int slot, int chunkX, int chunkZ) {
        CandidateSeed candidate = candidateSeed(state, placement, ring, slot);
        if (candidate == null) return null;
        double targetX = chunkX * 16.0 + 8.0;
        double targetZ = chunkZ * 16.0 + 8.0;
        int maxDelta = BIOME_SEARCH_BLOCKS + 16;
        if (Math.abs(candidate.x() - targetX) > maxDelta
                || Math.abs(candidate.z() - targetZ) > maxDelta) return null;
        return resolveCandidate(state, placement, candidate);
    }

    private static CandidateSeed candidateSeed(ChunkGeneratorStructureState state,
                                               ConcentricRingsStructurePlacement placement,
                                               int ring, int slot) {
        double distance = placement.distance();
        if (distance <= 0.0) return null;
        long seed = ringSeed(state, placement, ring * 31 + slot);
        double radius = distance * (4.0 + 6.0 * ring) + (unit(seed) - 0.5) * distance * 2.5;
        double angle = ringAngle(state, placement, ring) + TAU * slot / slotsInRing(state, placement, ring);
        int originX = RING_CENTER_BLOCK;
        int originZ = RING_CENTER_BLOCK;
        int sampleX = originX + (int) Math.round(Math.cos(angle) * radius * 16.0);
        int sampleZ = originZ + (int) Math.round(Math.sin(angle) * radius * 16.0);
        if (Math.abs((long) sampleX) > WORLD_EDGE_BLOCKS || Math.abs((long) sampleZ) > WORLD_EDGE_BLOCKS) return null;
        return new CandidateSeed(sampleX, sampleZ, seed);
    }

    private static ChunkPos resolveCandidate(ChunkGeneratorStructureState state,
                                             ConcentricRingsStructurePlacement placement,
                                             CandidateSeed candidate) {
        BiomeSource source = ((WorldDecayStructures.StateData) state).gv2$biomeSource();
        var match = source.findBiomeHorizontal(candidate.x(), 0, candidate.z(), BIOME_SEARCH_BLOCKS,
                placement.preferredBiomes()::contains, RandomSource.create(candidate.seed()),
                ((WorldDecayStructures.StateData) state).gv2$randomState());
        if (match == null) return null;
        BlockPos pos = match.getFirst();
        if (Math.abs((long) pos.getX()) > WORLD_EDGE_BLOCKS
                || Math.abs((long) pos.getZ()) > WORLD_EDGE_BLOCKS) return null;
        ChunkPos resolved = new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
        if (Math.abs((long) resolved.x() * 16L + 8L) > WORLD_EDGE_BLOCKS
                || Math.abs((long) resolved.z() * 16L + 8L) > WORLD_EDGE_BLOCKS) return null;
        return resolved;
    }

    private record CandidateSeed(int x, int z, long seed) {}

    private static long ringSeed(ChunkGeneratorStructureState state,
                                 ConcentricRingsStructurePlacement placement, int index) {
        return mix(((WorldDecayStructures.StateData) state).gv2$concentricRingsSeed()
                ^ ((long) placement.distance() << 48) ^ ((long) placement.spread() << 32)
                ^ ((long) placement.count() << 16) ^ index * 0x9e3779b97f4a7c15L);
    }

    private static double unit(long value) {
        return (mix(value) >>> 11) * 0x1.0p-53;
    }

    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
