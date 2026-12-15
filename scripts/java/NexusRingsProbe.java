package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.datafixers.util.Pair;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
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
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Far concentric-ring and native locator probe. It never requests chunks. */
public final class NexusRingsProbe implements ModInitializer {
    private static volatile boolean armed;
    private static volatile ServerLevel armedLevel;
    private static volatile ChunkPos expectedCandidate;
    private static volatile Holder<Structure> expectedStructure;
    private static volatile int nativeCandidateChecks;
    private MinecraftServer server;
    private int ticks;
    private boolean finished;
    private final List<String> checks = new ArrayList<>();
    private final List<Map<String, Object>> locations = new ArrayList<>();

    public static boolean armedFor(ServerLevel level) {
        return armed && level == armedLevel;
    }

    public static ChunkPos expectedCandidate() { return expectedCandidate; }
    public static Holder<Structure> expectedStructure() { return expectedStructure; }
    public static void recordNativeCandidate() { nativeCandidateChecks++; }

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
        ServerLevel level = server.overworld();
        ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
        var context = ((WorldDecayStructures.StateData) state).gv2$context();
        require(context != null && context.enabled(), "overworld ring context is attached");
        var registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        Holder<Structure> stronghold = registry.getOrThrow(ResourceKey.create(
                Registries.STRUCTURE, Identifier.withDefaultNamespace("stronghold")));
        ConcentricRingsStructurePlacement placement = state.getPlacementsForStructure(stronghold).stream()
                .filter(ConcentricRingsStructurePlacement.class::isInstance)
                .map(ConcentricRingsStructurePlacement.class::cast)
                .findFirst().orElseThrow(() -> new AssertionError("stronghold has no native concentric placement"));
        List<ChunkPos> vanilla = state.getRingPositionsFor(placement);
        require(vanilla != null && !vanilla.isEmpty(), "native vanilla stronghold positions remain available");

        checkRadius(level, state, placement, stronghold, vanilla, "100k", new BlockPos(100_000, level.getSeaLevel(), 0));
        checkRadius(level, state, placement, stronghold, vanilla, "1M", new BlockPos(1_000_000, level.getSeaLevel(), 0));
        checkRadius(level, state, placement, stronghold, vanilla, "30M", new BlockPos(30_000_000, level.getSeaLevel(), 0));
        checkRadius(level, state, placement, stronghold, vanilla, "diagonal-world-edge",
                new BlockPos(29_999_000, level.getSeaLevel(), 29_999_000));

        require(WorldDecayStructures.ringFrequencyFactor(30_000.0)
                        == WorldDecayStructures.ringFrequencyFactor(100_000_000.0),
                "ring density factor plateaus after 30,000 blocks");
        require(WorldDecayStructureRules.frequencyFactor(100_000.0)
                        > WorldDecayStructureRules.frequencyFactor(30_000.0),
                "other structure-frequency scaling keeps its 100,000-block curve");
    }

    private void checkRadius(ServerLevel level, ChunkGeneratorStructureState state,
                             ConcentricRingsStructurePlacement placement, Holder<Structure> stronghold,
                             List<ChunkPos> vanilla, String label, BlockPos from) {
        List<ChunkPos> first = NexusStrongholds.candidatesNear(state, placement, from, vanilla);
        List<ChunkPos> second = NexusStrongholds.candidatesNear(state, placement, from, vanilla);
        require(first.equals(second), label + " preferred-biome candidate list resolves deterministically");
        require(first.size() <= vanilla.size() + 15, label + " search remains bounded to 15 outer candidates");

        Map<ChunkPos, Boolean> loadedBefore = loadedState(level, first);
        ChunkPos candidate = first.stream().filter(pos -> !vanilla.contains(pos))
                .findFirst().orElseThrow(() -> new AssertionError(label
                        + " has a preferred-biome-resolved outer candidate"));
        require(NexusStrongholds.containsOuterCandidate(state, placement, candidate.x(), candidate.z()),
                label + " membership resolves the same preferred-biome candidate");
        require(placement.isStructureChunk(state, candidate.x(), candidate.z()),
                label + " candidate passes native isStructureChunk");
        StructureStart generated = stronghold.value().generate(stronghold, level.dimension(), level.registryAccess(),
                level.getChunkSource().getGenerator(), level.getChunkSource().getGenerator().getBiomeSource(),
                state.randomState().createClimateSampler(SamplerContext.EMPTY_UNCACHED), state.randomState(),
                server.getStructureTemplateManager(), level.getSeed(), candidate, 0, level,
                stronghold.value().biomes()::contains);
        require(generated.isValid(), label + " native stronghold generation returns a valid start");
        require(generated.getPieces().stream().anyMatch(StrongholdPieces.PortalRoom.class::isInstance),
                label + " native generated stronghold contains its portal room");
        require(first.contains(candidate), label + " native locate candidate comes from the same resolver");
        if (label.equals("diagonal-world-edge")) {
            require(candidate.getMiddleBlockX() > 29_980_000 && candidate.getMiddleBlockZ() > 29_980_000
                            && Math.abs(candidate.getMiddleBlockX() - from.getX()) <= 20_000
                            && Math.abs(candidate.getMiddleBlockZ() - from.getZ()) <= 20_000,
                    "diagonal probe candidate is near the square world corner on both axes");
        }

        expectedCandidate = candidate;
        expectedStructure = stronghold;
        armedLevel = level;
        nativeCandidateChecks = 0;
        armed = true;
        Pair<BlockPos, Holder<Structure>> located;
        try {
            located = level.getChunkSource().getGenerator().findNearestMapStructure(
                    level, HolderSet.direct(stronghold), from, 0, true);
        } finally {
            armed = false;
            armedLevel = null;
        }
        require(nativeCandidateChecks > 0, label + " traversed native concentric locate candidates");
        require(located != null && located.getSecond().equals(stronghold)
                        && located.getFirst().equals(placement.getLocatePos(candidate)),
                label + " synthetic native-locator hook returned the selected lazy ring candidate");
        require(loadedBefore.equals(loadedState(level, first)), label + " candidate resolution and locate loaded no chunks");

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", label);
        row.put("candidate", List.of(candidate.x(), candidate.z()));
        row.put("distance", Math.round(Math.hypot(candidate.getMiddleBlockX(), candidate.getMiddleBlockZ())));
        row.put("nativeCandidatesChecked", nativeCandidateChecks);
        locations.add(row);
    }

    private Map<ChunkPos, Boolean> loadedState(ServerLevel level, List<ChunkPos> positions) {
        Map<ChunkPos, Boolean> result = new LinkedHashMap<>();
        for (ChunkPos pos : positions) result.put(pos, level.hasChunk(pos.x(), pos.z()));
        return result;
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
        armedLevel = null;
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("status", failure == null ? "PASS" : "FAIL");
        report.put("checks", List.copyOf(checks));
        report.put("locations", List.copyOf(locations));
        report.put("locatorMode", "synthetic getStructureGeneratingAt hits; no existing structure starts are claimed");
        report.put("error", failure == null ? "" : failure.toString());
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
        System.out.println("NEXUS_RINGS_PROBE " + report);
    }
}
