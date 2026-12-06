package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.datafixers.util.Pair;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native placement and /locate coherence probe. It does not generate or modify chunks. */
public final class WorldDecayStructureProbe implements ModInitializer {
    private static volatile boolean armed;
    private static volatile ChunkPos expectedCandidate;
    private static volatile Holder<Structure> expectedStructure;
    private static volatile int locatorHits;
    private MinecraftServer server;
    private int ticks;
    private boolean finished;
    private final List<String> checks = new ArrayList<>();

    public static boolean armedFor(ChunkPos candidate) {
        return armed && candidate.equals(expectedCandidate);
    }

    public static Holder<Structure> expectedStructure() { return expectedStructure; }
    public static void recordLocatorHit() { locatorHits++; }

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> this.server = server);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (finished || this.server == null || ++ticks < 40) return;
            try {
                run();
                finish(null);
            } catch (Throwable failure) {
                finish(failure);
            }
        });
    }

    private void run() {
        ServerLevel overworld = server.overworld();
        var spawn = overworld.getRespawnData().pos();
        for (ServerLevel level : server.getAllLevels()) {
            ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
            WorldDecayStructures.Context context = ((WorldDecayStructures.StateData) state).gv2$context();
            require(context != null, "dimension generator state has attached immutable spawn context: " + level.dimension().identifier());
            double scale = level.dimensionType().coordinateScale();
            require(Math.abs(context.originX() - spawn.getX() / scale) < 1.0e-9
                            && Math.abs(context.originZ() - spawn.getZ() / scale) < 1.0e-9,
                    "spawn origin is converted into native dimension coordinates: " + level.dimension().identifier());
        }

        ChunkGeneratorStructureState state = overworld.getChunkSource().getGeneratorState();
        var context = ((WorldDecayStructures.StateData) state).gv2$context();
        var registry = overworld.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        Holder<Structure> village = registry.getOrThrow(ResourceKey.create(
                Registries.STRUCTURE, Identifier.withDefaultNamespace("village_plains")));
        RandomSpreadStructurePlacement villagePlacement = state.getPlacementsForStructure(village).stream()
                .filter(RandomSpreadStructurePlacement.class::isInstance)
                .map(RandomSpreadStructurePlacement.class::cast)
                .filter(placement -> ((WorldDecayStructures.PlacementAccess) placement).gv2$frequency() >= 0.999f)
                .findFirst().orElseThrow(() -> new AssertionError("village has no full-frequency random-spread placement"));

        ChunkPos addedVillage = findAddedPlacement(villagePlacement, state, context, 100_000.0);
        require(addedVillage != null, "distance-scaled random-spread placement exposes a valid extra village candidate");
        int spacing = villagePlacement.spacing();
        int gridX = Math.floorDiv(addedVillage.x(), spacing);
        int gridZ = Math.floorDiv(addedVillage.z(), spacing);
        List<ChunkPos> candidates = WorldDecayStructures.candidatesForCell(villagePlacement, state, gridX, gridZ);
        require(candidates.contains(addedVillage), "locate candidate is present in the shared deterministic cell set");
        require(villagePlacement.isStructureChunk(state, addedVillage.x(), addedVillage.z()),
                "the same added candidate passes the native generation placement predicate");

        expectedCandidate = addedVillage;
        expectedStructure = village;
        locatorHits = 0;
        armed = true;
        require(server.getWorldGenSettings().options().generateStructures(),"fixture world allows structure searches");
        BlockPos from = new BlockPos(addedVillage.getMiddleBlockX(), overworld.getSeaLevel(), addedVillage.getMiddleBlockZ());
        Pair<BlockPos, Holder<Structure>> located;
        try {
            located = overworld.getChunkSource().getGenerator().findNearestMapStructure(
                    overworld, HolderSet.direct(village), from, 0, true);
        } finally {
            armed = false;
        }
        require(locatorHits > 0, "native findNearestMapStructure inspected the added candidate through the shared locator path");
        require(located != null && located.getSecond().equals(village),
                "native findNearestMapStructure returned the deterministic added candidate");

        requireScaledSparseFrequency(overworld, state, context, registry);
    }

    private ChunkPos findAddedPlacement(RandomSpreadStructurePlacement placement,
                                        ChunkGeneratorStructureState state,
                                        WorldDecayStructures.Context context,
                                        double distance) {
        int spacing = placement.spacing();
        int centerX = (int) Math.floor((context.originX() + distance) / (spacing * 16.0));
        int centerZ = (int) Math.floor(context.originZ() / (spacing * 16.0));
        for (int dz = -40; dz <= 40; dz++) for (int dx = -40; dx <= 40; dx++) {
            int gridX = centerX + dx, gridZ = centerZ + dz;
            List<ChunkPos> candidates = WorldDecayStructures.candidatesForCell(placement, state, gridX, gridZ);
            for (int i = 1; i < candidates.size(); i++) {
                ChunkPos candidate = candidates.get(i);
                double candidateDistance = context.distance(candidate.getMiddleBlockX(), candidate.getMiddleBlockZ());
                if (Math.abs(candidateDistance - distance) < 8_000.0
                        && placement.isStructureChunk(state, candidate.x(), candidate.z())) return candidate;
            }
        }
        return null;
    }

    private void requireScaledSparseFrequency(ServerLevel level, ChunkGeneratorStructureState state,
                                               WorldDecayStructures.Context context,
                                               net.minecraft.core.Registry<Structure> registry) {
        Holder<Structure> sparse = sparsePlacementHolder(registry, state);
        require(sparse != null, "overworld has a native sparse structure placement to scale");
        RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) state.getPlacementsForStructure(sparse)
                .stream().filter(RandomSpreadStructurePlacement.class::isInstance).findFirst().orElseThrow();
        var access = (WorldDecayStructures.PlacementAccess) placement;
        float baseFrequency = access.gv2$frequency();
        double centerDistance = 100_000.0;
        float scaledFrequency = (float) WorldDecayStructureRules.effectiveFrequency(baseFrequency,
                WorldDecayStructureRules.frequencyFactor(centerDistance));
        require(scaledFrequency > baseFrequency && scaledFrequency < 1.0f,
                "sparse native frequency increases continuously while remaining below one at 100k");

        int spacing = placement.spacing();
        int centerX = (int) Math.floor((context.originX() + centerDistance) / (spacing * 16.0));
        int centerZ = (int) Math.floor(context.originZ() / (spacing * 16.0));
        boolean found = false;
        for (int dz = -85; dz <= 85 && !found; dz++) for (int dx = -85; dx <= 85 && !found; dx++) {
            int gridX = centerX + dx, gridZ = centerZ + dz;
            ChunkPos candidate = placement.getPotentialStructureChunk(
                    state.getLevelSeed(), gridX * spacing, gridZ * spacing);
            double candidateDistance = context.distance(candidate.getMiddleBlockX(), candidate.getMiddleBlockZ());
            if (Math.abs(candidateDistance - centerDistance) > 7_000.0) continue;
            if (access.gv2$frequencyReductionMethod().shouldGenerate(state.getLevelSeed(), access.gv2$salt(),
                    candidate.x(), candidate.z(), baseFrequency)) continue;
            if (!placement.isStructureChunk(state, candidate.x(), candidate.z())) continue;
            float actualScaledFrequency = (float) WorldDecayStructureRules.effectiveFrequency(baseFrequency,
                    WorldDecayStructureRules.frequencyFactor(candidateDistance));
            require(access.gv2$frequencyReductionMethod().shouldGenerate(state.getLevelSeed(), access.gv2$salt(),
                    candidate.x(), candidate.z(), actualScaledFrequency),
                    "scaled candidate passes the exact native frequency reducer");
            found = true;
        }
        require(found, "native sparse candidate rejected at p0 is accepted by production pNew placement predicate");
    }

    private Holder<Structure> sparsePlacementHolder(net.minecraft.core.Registry<Structure> registry,
                                                      ChunkGeneratorStructureState state) {
        for (String id : List.of("buried_treasure", "mineshaft")) {
            Holder<Structure> holder = registry.getOrThrow(ResourceKey.create(
                    Registries.STRUCTURE, Identifier.withDefaultNamespace(id)));
            for (var placement : state.getPlacementsForStructure(holder)) {
                if (placement instanceof RandomSpreadStructurePlacement spread
                        && ((WorldDecayStructures.PlacementAccess) spread).gv2$frequency() > 0.0f
                        && ((WorldDecayStructures.PlacementAccess) spread).gv2$frequency() < 1.0f) return holder;
            }
        }
        return null;
    }

    private void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks.add(message);
    }

    private void finish(Throwable failure) {
        if (finished) return;
        finished = true;
        if (failure != null) failure.printStackTrace();
        armed = false;
        var report = new LinkedHashMap<String, Object>();
        report.put("status", failure == null ? "PASS" : "FAIL");
        report.put("checks", List.copyOf(checks));
        report.put("locatorHits", locatorHits);
        report.put("error", failure == null ? "" : failure.toString());
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
        System.out.println("WORLD_DECAY_STRUCTURE_PROBE " + report);
    }
}
