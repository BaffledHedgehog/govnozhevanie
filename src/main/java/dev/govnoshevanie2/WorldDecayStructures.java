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

    private WorldDecayStructures() {}

    /** Concentric outer-ring density stops changing after the 30,000-block transition. */
    public static double ringFrequencyFactor(double distance) {
        return WorldDecayStructureRules.frequencyFactor(Math.min(distance, 30_000.0));
    }

    public record Context(boolean enabled, long seed, double originX, double originZ) {
        double distance(double x, double z) {
            return Math.hypot(x - originX, z - originZ);
        }
    }

    /** Implemented by the per-dimension generator state mixin. */
    public interface StateData {
        Context gv2$context();
        void gv2$setContext(Context context);
        long gv2$concentricRingsSeed();
        net.minecraft.world.level.biome.BiomeSource gv2$biomeSource();
        net.minecraft.world.level.levelgen.RandomState gv2$randomState();
    }

    public static ChunkGeneratorStructureState attach(ChunkGeneratorStructureState state, ServerLevel level) {
        var overworld = level.getServer().overworld();
        BlockPos spawn = (overworld == null ? level : overworld).getRespawnData().pos();
        double coordinateScale = level.dimensionType().coordinateScale();
        ((StateData) state).gv2$setContext(new Context(
                !NexusProfile.isNexus(PhantomTerrainSampler.sourceDimension(level)), level.getSeed(),
                spawn.getX() / coordinateScale, spawn.getZ() / coordinateScale));
        return state;
    }

    public static boolean passesScaledFrequency(
            AbstractSpreadingStructurePlacement placement,
            ChunkGeneratorStructureState state,
            int x,
            int z) {
        Context context = ((StateData) state).gv2$context();
        double distance = context == null || !context.enabled()
                ? 0.0 : context.distance(x * 16.0 + 8.0, z * 16.0 + 8.0);
        double factor = context == null || !context.enabled() ? 1.0 : WorldDecayStructureRules.frequencyFactor(distance);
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
