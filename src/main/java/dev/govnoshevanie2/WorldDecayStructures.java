package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement.FrequencyReductionMethod;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

import java.util.ArrayList;
import java.util.List;

/** Deterministic, spawn-relative structure frequency scaling. */
public final class WorldDecayStructures {
    private static final int MAX_EXTRA_RING_POSITIONS = 4095;
    private static final int RING_SEARCH_RADIUS_BLOCKS = 112;

    private WorldDecayStructures() {}

    public record Context(boolean enabled, long seed, double originX, double originZ) {
        double distance(double x, double z) {
            return Math.hypot(x - originX, z - originZ);
        }
    }

    /** Implemented by the per-dimension generator state mixin. */
    public interface StateData {
        Context gv2$context();
        void gv2$setContext(Context context);
        net.minecraft.world.level.biome.BiomeSource gv2$biomeSource();
        net.minecraft.world.level.levelgen.RandomState gv2$randomState();
    }

    public static ChunkGeneratorStructureState attach(ChunkGeneratorStructureState state, ServerLevel level) {
        BlockPos spawn = level.dimension().equals(Level.OVERWORLD)
                ? level.getRespawnData().pos()
                : level.getServer().overworld().getRespawnData().pos();
        double coordinateScale = level.dimensionType().coordinateScale();
        ((StateData) state).gv2$setContext(new Context(
                true, level.getSeed(), spawn.getX() / coordinateScale, spawn.getZ() / coordinateScale));
        return state;
    }

    public static boolean passesScaledFrequency(
            AbstractSpreadingStructurePlacement placement,
            ChunkGeneratorStructureState state,
            int x,
            int z) {
        Context context = ((StateData) state).gv2$context();
        double distance = context == null ? 0.0 : context.distance(x * 16.0 + 8.0, z * 16.0 + 8.0);
        double factor = WorldDecayStructureRules.frequencyFactor(distance);
        float effective = (float) WorldDecayStructureRules.effectiveFrequency(
                ((PlacementAccess) placement).gv2$frequency(), factor);
        return ((PlacementAccess) placement).gv2$frequencyReductionMethod()
                .shouldGenerate(state.getLevelSeed(), ((PlacementAccess) placement).gv2$salt(), x, z, effective);
    }

    public static boolean isAdditionalRandomSpreadChunk(
            RandomSpreadStructurePlacement placement,
            ChunkGeneratorStructureState state,
            int spacing,
            int separation,
            RandomSpreadType spreadType,
            int x,
            int z) {
        Context context = ((StateData) state).gv2$context();
        if (context == null || !context.enabled() || spacing <= separation) return false;

        int gridX = Math.floorDiv(x, spacing);
        int gridZ = Math.floorDiv(z, spacing);
        long seed = state.getLevelSeed();
        ChunkPos vanilla = placement.getPotentialStructureChunk(seed, gridX * spacing, gridZ * spacing);
        if (vanilla.x() == x && vanilla.z() == z) return false;

        double distance = context.distance((gridX + 0.5) * spacing * 16.0,
                (gridZ + 0.5) * spacing * 16.0);
        double factor = WorldDecayStructureRules.geometryFactor(
                ((PlacementAccess) placement).gv2$frequency(), WorldDecayStructureRules.frequencyFactor(distance));
        if (factor <= 1.0) return false;

        int maxAxis = Math.min(16, spacing / (separation + 1));
        if (maxAxis <= 1) return false;
        int axis = Math.min(maxAxis, Math.max(2, (int) Math.ceil(Math.sqrt(factor))));
        int capacity = axis * axis;
        factor = Math.min(factor, capacity);

        int localX = x - gridX * spacing;
        int localZ = z - gridZ * spacing;
        int subX = Math.min(axis - 1, (int) ((long) localX * axis / spacing));
        int subZ = Math.min(axis - 1, (int) ((long) localZ * axis / spacing));
        int baseSubX = Math.min(axis - 1, (int) ((long) (vanilla.x() - gridX * spacing) * axis / spacing));
        int baseSubZ = Math.min(axis - 1, (int) ((long) (vanilla.z() - gridZ * spacing) * axis / spacing));
        if (subX == baseSubX && subZ == baseSubZ) return false;

        double inclusionProbability = WorldDecayStructureRules.extraCellProbability(factor, capacity);
        if (!WorldDecayStructureRules.selectsExtraCell(seed, placementSalt(placement), gridX, gridZ,
                subX, subZ, inclusionProbability)) {
            return false;
        }

        ChunkPos candidate = candidateForSubcell(seed, placementSalt(placement), gridX, gridZ,
                subX, subZ, spacing, separation, spreadType, axis);
        return candidate.x() == x && candidate.z() == z;
    }

    /** Candidate set shared by worldgen and the native nearest-structure locator. */
    public static List<ChunkPos> candidatesForCell(RandomSpreadStructurePlacement placement,
                                                    ChunkGeneratorStructureState state,
                                                    int gridX, int gridZ) {
        int spacing = placement.spacing();
        int separation = placement.separation();
        ChunkPos vanilla = placement.getPotentialStructureChunk(
                state.getLevelSeed(), gridX * spacing, gridZ * spacing);
        List<ChunkPos> candidates = new ArrayList<>(4);
        candidates.add(vanilla);
        double factor = geometryFactor(placement, state, gridX, gridZ, spacing);
        int maxAxis = Math.min(16, spacing / (separation + 1));
        int axis = factor <= 1.0 || maxAxis <= 1 ? 1
                : Math.min(maxAxis, Math.max(2, (int) Math.ceil(Math.sqrt(factor))));
        if (axis <= 1) return List.copyOf(candidates);
        int capacity = axis * axis;
        double inclusionProbability = WorldDecayStructureRules.extraCellProbability(factor, capacity);
        int baseSubX = Math.min(axis - 1, (int) ((long) (vanilla.x() - gridX * spacing) * axis / spacing));
        int baseSubZ = Math.min(axis - 1, (int) ((long) (vanilla.z() - gridZ * spacing) * axis / spacing));
        int salt = placementSalt(placement);
        long seed = state.getLevelSeed();
        for (int subZ = 0; subZ < axis; subZ++) for (int subX = 0; subX < axis; subX++) {
            if (subX == baseSubX && subZ == baseSubZ) continue;
            if (!WorldDecayStructureRules.selectsExtraCell(seed, salt, gridX, gridZ, subX, subZ,
                    inclusionProbability)) continue;
            ChunkPos candidate = candidateForSubcell(seed, salt, gridX, gridZ, subX, subZ,
                    spacing, separation, placement.spreadType(), axis);
            if (!candidates.contains(candidate)) candidates.add(candidate);
        }
        return List.copyOf(candidates);
    }

    /** Called on the completion thread of the native asynchronous ring future. */
    public static List<ChunkPos> expandRingPositions(
            ChunkGeneratorStructureState state,
            ConcentricRingsStructurePlacement placement,
            List<ChunkPos> vanillaPositions) {
        Context context = ((StateData) state).gv2$context();
        if (context == null || !context.enabled() || vanillaPositions.isEmpty()) return vanillaPositions;

        int extraBudget = Math.min(MAX_EXTRA_RING_POSITIONS,
                Math.max(0, MAX_EXTRA_RING_POSITIONS - vanillaPositions.size()));
        if (extraBudget == 0) return vanillaPositions;

        List<ChunkPos> expanded = new ArrayList<>(vanillaPositions.size() + extraBudget);
        expanded.addAll(vanillaPositions);
        var preferredBiomes = placement.preferredBiomes();
        for (int siteIndex = 0; siteIndex < vanillaPositions.size() && expanded.size() - vanillaPositions.size() < extraBudget; siteIndex++) {
            ChunkPos site = vanillaPositions.get(siteIndex);
            double distance = context.distance(site.getMiddleBlockX(), site.getMiddleBlockZ());
            double ringFactor = WorldDecayStructureRules.geometryFactor(
                    ((PlacementAccess) placement).gv2$frequency(), WorldDecayStructureRules.frequencyFactor(distance));
            double requestedExtras = Math.min(extraBudget - (expanded.size() - vanillaPositions.size()), ringFactor - 1.0);
            int whole = (int) requestedExtras;
            double fractional = requestedExtras - whole;
            long siteSeed = mix(state.getLevelSeed() ^ ((long) site.x() << 32) ^ (site.z() & 0xffffffffL)
                    ^ placement.distance() * 0x9e3779b97f4a7c15L ^ placement.spread());
            if (unitHash(siteSeed, 0x6a09e667, siteIndex, 0, 0, 0) < fractional) whole++;

            for (int extra = 0; extra < whole && expanded.size() - vanillaPositions.size() < extraBudget; extra++) {
                long candidateSeed = mix(siteSeed + extra * 0x9e3779b97f4a7c15L);
                double angle = ((candidateSeed >>> 11) * 0x1.0p-53) * (Math.PI * 2.0);
                int radius = 16 + (int) ((candidateSeed >>> 42) & 15);
                int sampleX = site.getMiddleBlockX() + (int) Math.round(Math.cos(angle) * radius * 16.0);
                int sampleZ = site.getMiddleBlockZ() + (int) Math.round(Math.sin(angle) * radius * 16.0);
                RandomSource random = RandomSource.create(candidateSeed);
                var match = ((StateData) state).gv2$biomeSource().findBiomeHorizontal(sampleX, 0, sampleZ,
                        RING_SEARCH_RADIUS_BLOCKS, holder -> preferredBiomes.contains(holder), random,
                        ((StateData) state).gv2$randomState());
                if (match == null) continue;
                BlockPos pos = match.getFirst();
                ChunkPos candidate = new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
                if (!expanded.contains(candidate)) expanded.add(candidate);
            }
        }
        return List.copyOf(expanded);
    }

    private static int placementSalt(StructurePlacement placement) {
        return ((PlacementAccess) (AbstractSpreadingStructurePlacement) placement).gv2$salt();
    }

    private static double geometryFactor(RandomSpreadStructurePlacement placement,
                                         ChunkGeneratorStructureState state, int gridX, int gridZ, int spacing) {
        Context context = ((StateData) state).gv2$context();
        if (context == null || !context.enabled()) return 1.0;
        double distance = context.distance((gridX + 0.5) * spacing * 16.0,
                (gridZ + 0.5) * spacing * 16.0);
        return WorldDecayStructureRules.geometryFactor(((PlacementAccess) placement).gv2$frequency(),
                WorldDecayStructureRules.frequencyFactor(distance));
    }

    private static ChunkPos candidateForSubcell(long seed, int salt, int gridX, int gridZ,
                                                int subX, int subZ, int spacing, int separation,
                                                RandomSpreadType spreadType, int axis) {
        int startX = (int) ((long) subX * spacing / axis);
        int endX = (int) ((long) (subX + 1) * spacing / axis);
        int startZ = (int) ((long) subZ * spacing / axis);
        int endZ = (int) ((long) (subZ + 1) * spacing / axis);
        int spreadX = endX - startX - separation;
        int spreadZ = endZ - startZ - separation;
        if (spreadX <= 0 || spreadZ <= 0) return new ChunkPos(gridX * spacing + startX, gridZ * spacing + startZ);
        RandomSource random = RandomSource.create(mix(seed ^ salt
                ^ ((long) gridX << 32) ^ (gridZ & 0xffffffffL)
                ^ ((long) subX * 0x9e3779b97f4a7c15L)
                ^ ((long) subZ * 0xc2b2ae3d27d4eb4fL)));
        return new ChunkPos(gridX * spacing + startX + spreadType.evaluate(random, spreadX),
                gridZ * spacing + startZ + spreadType.evaluate(random, spreadZ));
    }

    private static double unitHash(long seed, int salt, int x, int z, int subX, int subZ) {
        long hash = mix(seed ^ (long) salt * 0x9e3779b97f4a7c15L ^ (long) x * 0x632be59bd9b4e019L
                ^ (long) z * 0xc6bc279692b5cc83L ^ (long) subX * 0x94d049bb133111ebL
                ^ (long) subZ * 0xbf58476d1ce4e5b9L);
        return (hash >>> 11) * 0x1.0p-53;
    }

    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }

    /** Implemented by the AbstractSpreadingStructurePlacement accessor mixin. */
    public interface PlacementAccess {
        int gv2$salt();
        float gv2$frequency();
        FrequencyReductionMethod gv2$frequencyReductionMethod();
    }
}
