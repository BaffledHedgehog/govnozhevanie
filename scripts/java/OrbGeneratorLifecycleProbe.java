package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Observes native orb-generator state across unload and restart lifecycle phases. */
public final class OrbGeneratorLifecycleProbe implements ModInitializer {
    private static final String PHASE_PROPERTY = "gv2.orbLifecyclePhase";
    private static final String TICKS_PROPERTY = "gv2.orbLifecycleTicks";
    private static final String REPORT_PROPERTY = "gv2.orbLifecycleReport";
    private static final int RUN_TICKS = boundedTicks();
    private static final int SEED_WARMUP = 100;
    private static final int SEED_NORMAL_TICKS = 100;
    private static final int VERIFY_WARMUP = 100;
    private static final int SAMPLE_PERIOD = 100;
    private static final int AGE_SAMPLE_PERIOD = 20;

    private static final int SNAPSHOT_X = -592, SNAPSHOT_Y = 65, SNAPSHOT_Z = 1420;
    private static final BlockPos DROP_A = new BlockPos(-592, 65, 1415);
    private static final BlockPos DROP_B = new BlockPos(-592, 65, 1425);
    private static final BlockPos MAIN_CLOCK_A = new BlockPos(-600, 63, 1421);
    private static final BlockPos MAIN_CLOCK_B = new BlockPos(-600, 63, 1422);
    private static final BlockPos INTAKE_HOPPER_A = new BlockPos(-592, 64, 1417);
    private static final BlockPos INTAKE_HOPPER_B = new BlockPos(-592, 64, 1423);
    private static final List<BlockPos> HOPPERS = List.of(MAIN_CLOCK_A, MAIN_CLOCK_B,
            INTAKE_HOPPER_A, INTAKE_HOPPER_B);
    private static final AABB ITEM_AREA = new AABB(-610, 48, 1398, -578, 80, 1440);
    private static final List<Long> CHUNKS = chunks();

    private final String phase = System.getProperty(PHASE_PROPERTY, "");
    private final ServerLevel[] levelRef = new ServerLevel[1];
    private final List<Long> forcedByProbe = new ArrayList<>();
    private final Map<BlockPos, HopperStats> hoppers = new LinkedHashMap<>();
    private final Map<BlockPos, Map<String, Object>> latestHoppers = new LinkedHashMap<>();
    private final Map<UUID, Integer> lastEntityAges = new HashMap<>();
    private final List<Map<String, Object>> entityAgeSamples = new ArrayList<>();
    private final List<Map<String, Object>> samples = new ArrayList<>();

    private boolean started, chunksRequested, ballsSpawned, observationStarted, finished;
    private int serverTicks, seedWarmupTicks, seedNormalTicks, verifyWarmupTicks, observedTicks;
    private int entityAgeResetCount, maxObservedBallAge, maxObservedSuspensionAge;
    private int lastObservedBallEntities, lastObservedSuspensionEntities;
    private long startGameTime, endGameTime;
    private String setupError = "";

    @Override public void onInitialize() {
        if (phase.equals("idle") || phase.equals("idle-restart")) {
            new OrbGeneratorIdleProbe().onInitialize();
            return;
        }
        for (BlockPos pos : HOPPERS) {
            hoppers.put(pos, new HopperStats());
            latestHoppers.put(pos, observation(pos, false, false, false, false,
                    null, false, "not_observed_yet"));
        }
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            levelRef[0] = server.overworld();
            started = true;
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!finished) finish(server, "server stopped before lifecycle phase completed", false);
        });
    }

    private void tick(MinecraftServer server) {
        if (finished || !started || levelRef[0] == null) return;
        ServerLevel level = levelRef[0];
        serverTicks++;
        try {
            switch (phase) {
                case "seed" -> tickSeed(server, level);
                case "observe" -> tickObserve(server, level);
                case "verify" -> tickVerify(server, level);
                default -> finish(server, "invalid or missing lifecycle phase property", true);
            }
        } catch (Throwable problem) {
            finish(server, problem.toString(), true);
            problem.printStackTrace();
        }
    }

    private void tickSeed(MinecraftServer server, ServerLevel level) {
        if (!chunksRequested) {
            forceNine(level);
            for (long key : CHUNKS) level.getChunk(ChunkPos.getX(key), ChunkPos.getZ(key));
            validateNativeFixture(level);
            chunksRequested = true;
            return;
        }
        if (!allChunksLoaded(level)) {
            if (serverTicks > 1200) throw new AssertionError("seed fixture chunks did not load");
            return;
        }
        if (seedWarmupTicks < SEED_WARMUP) {
            seedWarmupTicks++;
            return;
        }
        if (!ballsSpawned) {
            int before = countLoadedItems(level).balls();
            if (before != 0) throw new AssertionError("seed fixture already has " + before + " orb items");
            dispense(level, DROP_A);
            dispense(level, DROP_B);
            int after = countLoadedItems(level).balls();
            if (after != 2) throw new AssertionError("native droppers did not create exactly two orbs: " + after);
            ballsSpawned = true;
            return;
        }
        if (seedNormalTicks < SEED_NORMAL_TICKS) {
            seedNormalTicks++;
            return;
        }
        if (!observationStarted) {
            releaseProbeForces(level);
            beginObservation(level);
        }
        observeOneTick(level);
        if (observedTicks >= RUN_TICKS) finish(server, "", true);
    }

    private void tickObserve(MinecraftServer server, ServerLevel level) {
        if (!observationStarted) {
            beginObservation(level);
        }
        observeOneTick(level);
        if (observedTicks >= RUN_TICKS) finish(server, "", true);
    }

    private void tickVerify(MinecraftServer server, ServerLevel level) {
        if (!chunksRequested) {
            startGameTime = level.getGameTime();
            forceNine(level);
            for (long key : CHUNKS) level.getChunk(ChunkPos.getX(key), ChunkPos.getZ(key));
            chunksRequested = true;
            return;
        }
        if (!allChunksLoaded(level)) {
            if (serverTicks > 1200) throw new AssertionError("verification chunks did not load");
            return;
        }
        if (verifyWarmupTicks < VERIFY_WARMUP) {
            verifyWarmupTicks++;
            return;
        }
        var counts = countLoadedItems(level);
        var entityAges = observeEntities(level);
        String itemStatus = counts.balls() == 2 ? "PASS" : "FAIL";
        String suspensionStatus = counts.suspensions() == 0 ? "PASS" : "FAIL";
        String status = itemStatus.equals("PASS") && suspensionStatus.equals("PASS") ? "PASS" : "FAIL";
        String errorCode = counts.balls() != 2 ? "item_lost" : counts.suspensions() != 0 ? "suspension_present" : "";
        var report = baseReport(server, level);
        report.put("status", status);
        report.put("error_code", errorCode);
        report.put("clock_status", "NOT_OBSERVED_IN_VERIFY_PHASE");
        report.put("item_status", itemStatus);
        report.put("suspension_status", suspensionStatus);
        report.put("verification_forced_chunks", CHUNKS.size());
        report.put("all_verification_chunks_loaded", allChunksLoaded(level));
        report.put("ball_entity_count", counts.ballEntities());
        report.put("ball_container_count", counts.ballContainers());
        report.put("total_ball_items", counts.balls());
        report.put("suspension_entity_count", counts.suspensionEntities());
        report.put("suspension_container_count", counts.suspensionContainers());
        report.put("total_suspensions", counts.suspensions());
        report.put("entity_age_observations", entityAges);
        report.put("note", "Item counts are authoritative only after all nine owned fixture chunks loaded.");
        writeReport(report);
        System.out.println("GV2_ORB_LIFECYCLE " + phase + " " + status + " " + report);
        finishAfterReport(server);
    }

    private void beginObservation(ServerLevel level) {
        observationStarted = true;
        observedTicks = 0;
        startGameTime = level.getGameTime();
        level.getServer().tickRateManager().requestGameToSprint(RUN_TICKS);
        for (HopperStats stats : hoppers.values()) stats.reset();
        lastEntityAges.clear();
        samples.clear();
        entityAgeSamples.clear();
    }

    private void observeOneTick(ServerLevel level) {
        observedTicks++;
        observeHoppers(level);
        if (observedTicks % AGE_SAMPLE_PERIOD == 0) observeEntities(level);
        if (observedTicks % SAMPLE_PERIOD == 0) samples.add(sample(level));
    }

    private void observeHoppers(ServerLevel level) {
        for (BlockPos pos : HOPPERS) {
            long chunkKey = ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4);
            boolean chunkTicking = level.getChunkSource().isPositionTicking(chunkKey);
            boolean blocksTicking = level.shouldTickBlocksAt(chunkKey);
            boolean entitiesTicking = level.isPositionTickingWithEntitiesLoaded(chunkKey);
            HopperStats stats = hoppers.get(pos);
            if (chunkTicking) stats.chunkTickingTicks++;
            if (blocksTicking) stats.blocksTickingTicks++;
            if (entitiesTicking) stats.entitiesTickingTicks++;

            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey));
            if (chunk == null) {
                stats.unloadedTicks++;
                latestHoppers.put(pos, observation(pos, false, chunkTicking, blocksTicking, entitiesTicking,
                        null, false, "chunk_not_loaded"));
                continue;
            }
            if (!blocksTicking) {
                stats.blocksNotTickingTicks++;
                latestHoppers.put(pos, observation(pos, true, chunkTicking, false, entitiesTicking,
                        null, false, "block_tick_not_available"));
                continue;
            }

            var state = chunk.getBlockState(pos);
            if (!state.is(Blocks.HOPPER)) {
                stats.missingHopperTicks++;
                latestHoppers.put(pos, observation(pos, true, chunkTicking, true, entitiesTicking,
                        null, false, "hopper_missing"));
                continue;
            }
            stats.sampledTicks++;
            boolean enabled = state.getValue(HopperBlock.ENABLED);
            if (enabled) stats.enabledTicks++;
            if (stats.previousEnabled != null && stats.previousEnabled != enabled) stats.transitions++;
            stats.previousEnabled = enabled;
            boolean blockEntityPresent = chunk.getBlockEntities().get(pos) instanceof HopperBlockEntity;
            latestHoppers.put(pos, observation(pos, true, chunkTicking, true, entitiesTicking,
                    enabled, blockEntityPresent, blockEntityPresent ? "" : "hopper_block_entity_missing"));
            if (!blockEntityPresent) stats.missingHopperTicks++;
        }
    }

    private static Map<String, Object> observation(BlockPos pos, boolean loaded, boolean chunkTicking,
            boolean blocksTicking, boolean entitiesTicking, Boolean enabled, boolean blockEntity, String reason) {
        var result = new LinkedHashMap<String, Object>();
        result.put("position", pos.toShortString());
        result.put("chunk_loaded", loaded);
        result.put("chunk_ticking", chunkTicking);
        result.put("blocks_ticking", blocksTicking);
        result.put("entities_ticking", entitiesTicking);
        result.put("enabled", enabled);
        result.put("block_entity_present", blockEntity);
        result.put("skipped_reason", reason);
        return result;
    }

    private Map<String, Object> sample(ServerLevel level) {
        var current = new LinkedHashMap<String, Object>();
        for (BlockPos pos : HOPPERS) current.put(pos.toShortString(), latestHoppers.get(pos));
        current.put("game_time", level.getGameTime());
        current.put("observed_tick", observedTicks);
        current.put("entity_counts", countEntities(level));
        current.put("copper_network_tickets", networkTicketSnapshot(level));
        return current;
    }

    private Map<String, Object> networkTicketSnapshot(ServerLevel level) {
        var result = new LinkedHashMap<String, Object>();
        CopperNetworks.Network network = CopperNetworks.get(level);
        if (network == null) {
            result.put("network_available", false);
            return result;
        }
        result.put("network_available", true);
        result.put("desired", ticketPositions(network.desiredTickets));
        result.put("installed", ticketPositions(network.installedTickets));
        result.put("restore_pending", ticketPositions(network.restoreTickets));
        result.put("restore_load_pending", ticketPositions(network.restoreTicketLoads));
        result.put("persistent", ticketPositions(network.data.tickets));
        return result;
    }

    private static List<List<Integer>> ticketPositions(Iterable<Long> keys) {
        var result = new ArrayList<List<Integer>>();
        for (long key : keys) result.add(List.of(ChunkPos.getX(key), ChunkPos.getZ(key)));
        result.sort((first, second) -> first.get(0).equals(second.get(0))
                ? Integer.compare(first.get(1), second.get(1)) : Integer.compare(first.get(0), second.get(0)));
        return result;
    }

    private Map<String, Object> observeEntities(ServerLevel level) {
        int balls = 0, suspensions = 0;
        var observed = new ArrayList<Map<String, Object>>();
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, ITEM_AREA)) {
            boolean ball = item.getItem().is(Content.OBSCENE_BALL);
            boolean suspension = item.getItem().is(Content.DRILLING_SUSPENSION);
            if (!ball && !suspension) continue;
            if (ball) {
                balls += item.getItem().getCount();
                maxObservedBallAge = Math.max(maxObservedBallAge, item.getAge());
            }
            if (suspension) {
                suspensions += item.getItem().getCount();
                maxObservedSuspensionAge = Math.max(maxObservedSuspensionAge, item.getAge());
            }
            Integer previous = lastEntityAges.put(item.getUUID(), item.getAge());
            if (previous != null && item.getAge() < previous) entityAgeResetCount++;
            observed.add(Map.of("uuid", item.getUUID().toString(), "item", ball ? "orb" : "suspension",
                    "count", item.getItem().getCount(), "age", item.getAge(), "position", item.position().toString()));
        }
        lastObservedBallEntities = balls;
        lastObservedSuspensionEntities = suspensions;
        var result = Map.<String, Object>of("observed_tick", observedTicks, "game_time", level.getGameTime(),
                "ball_entities", balls, "suspension_entities", suspensions, "entities", observed);
        if (entityAgeSamples.size() < 700) entityAgeSamples.add(result);
        return result;
    }

    private Map<String, Integer> countEntities(ServerLevel level) {
        int balls = 0, suspensions = 0;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, ITEM_AREA)) {
            if (item.getItem().is(Content.OBSCENE_BALL)) balls += item.getItem().getCount();
            if (item.getItem().is(Content.DRILLING_SUSPENSION)) suspensions += item.getItem().getCount();
        }
        return Map.of("balls", balls, "suspensions", suspensions);
    }

    private void validateNativeFixture(ServerLevel level) {
        for (int z : List.of(1417, 1423)) {
            BlockPos pos = new BlockPos(-592, 65, z);
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) throw new AssertionError("seed chamber chunk not loaded: " + pos);
            var slab = chunk.getBlockState(pos);
            if (!slab.is(Blocks.OAK_SLAB) || slab.getValue(SlabBlock.TYPE) != SlabType.BOTTOM
                    || !slab.getValue(BlockStateProperties.WATERLOGGED))
                throw new AssertionError("saved waterlogged bottom slab chamber missing at " + pos + ": " + slab);
        }
    }

    private void dispense(ServerLevel level, BlockPos pos) {
        long key = ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4);
        LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
        if (chunk == null) throw new AssertionError("dropper chunk not loaded at " + pos);
        var state = chunk.getBlockState(pos);
        if (!state.is(Blocks.DROPPER)) throw new AssertionError("native dropper missing at " + pos + ": " + state);
        if (!(chunk.getBlockEntities().get(pos) instanceof DispenserBlockEntity blockEntity))
            throw new AssertionError("native dropper block entity missing at " + pos);
        new DefaultDispenseItemBehavior().dispense(new BlockSource(level, pos, state, blockEntity),
                new ItemStack(Content.OBSCENE_BALL));
    }

    private void forceNine(ServerLevel level) {
        for (long key : CHUNKS) {
            int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
            if (!level.getForceLoadedChunks().contains(key)) {
                level.setChunkForced(x, z, true);
                forcedByProbe.add(key);
            }
        }
    }

    private void releaseProbeForces(ServerLevel level) {
        for (long key : forcedByProbe) level.setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), false);
        forcedByProbe.clear();
    }

    private static boolean allChunksLoaded(ServerLevel level) {
        for (long key : CHUNKS)
            if (level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) == null) return false;
        return true;
    }

    private ItemCounts countLoadedItems(ServerLevel level) {
        int ballEntities = 0, suspensionEntities = 0;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, ITEM_AREA)) {
            if (item.getItem().is(Content.OBSCENE_BALL)) ballEntities += item.getItem().getCount();
            if (item.getItem().is(Content.DRILLING_SUSPENSION)) suspensionEntities += item.getItem().getCount();
        }
        int ballContainers = 0, suspensionContainers = 0, loadedChunks = 0;
        for (long key : CHUNKS) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
            if (chunk == null) continue;
            loadedChunks++;
            for (var blockEntity : chunk.getBlockEntities().values()) if (blockEntity instanceof Container container) {
                for (int slot = 0; slot < container.getContainerSize(); slot++) {
                    var stack = container.getItem(slot);
                    if (stack.is(Content.OBSCENE_BALL)) ballContainers += stack.getCount();
                    if (stack.is(Content.DRILLING_SUSPENSION)) suspensionContainers += stack.getCount();
                }
            }
        }
        return new ItemCounts(ballEntities, ballContainers, suspensionEntities, suspensionContainers, loadedChunks);
    }

    private void finish(MinecraftServer server, String error, boolean halt) {
        if (finished) return;
        finished = true;
        if (levelRef[0] != null) {
            endGameTime = levelRef[0].getGameTime();
            releaseProbeForces(levelRef[0]);
        }
        var report = baseReport(server, levelRef[0]);
        report.put("error", error);
        report.put("error_code", error.isEmpty() ? "" : phase.equals("seed") && !ballsSpawned ? "fixture_setup_failed" : "phase_interrupted");
        report.put("status", error.isEmpty() ? phaseStatus() : "INCOMPLETE");
        report.put("clock_status", clockStatus());
        report.put("item_status", phase.equals("verify") ? "see_verification_report" : "DEFERRED_UNTIL_VERIFY");
        report.put("suspension_status", phase.equals("verify") ? "see_verification_report" : "DEFERRED_UNTIL_VERIFY");
        report.put("hopper_tick_metrics", hopperMetrics());
        if (levelRef[0] != null) report.put("copper_network_tickets", networkTicketSnapshot(levelRef[0]));
        report.put("final_loaded_entity_counts", levelRef[0] == null ? Map.of() : countEntities(levelRef[0]));
        report.put("seed_warmup_ticks", seedWarmupTicks);
        report.put("seed_normal_ticks", seedNormalTicks);
        report.put("observed_ticks", observedTicks);
        report.put("run_ticks_requested", RUN_TICKS);
        report.put("entity_age_reset_count_within_process", entityAgeResetCount);
        report.put("maximum_observed_ball_age", maxObservedBallAge);
        report.put("maximum_observed_suspension_age", maxObservedSuspensionAge);
        report.put("last_observed_ball_entities", lastObservedBallEntities);
        report.put("last_observed_suspension_entities", lastObservedSuspensionEntities);
        report.put("entity_age_samples", entityAgeSamples);
        report.put("samples", samples);
        writeReport(report);
        System.out.println("GV2_ORB_LIFECYCLE " + phase + " " + report.get("status") + " " + report);
        if (halt && server != null) server.halt(false);
    }

    private void finishAfterReport(MinecraftServer server) {
        if (finished) return;
        finished = true;
        releaseProbeForces(levelRef[0]);
        server.halt(false);
    }

    private String phaseStatus() {
        if (phase.equals("verify")) return "PASS";
        if (hasClockObservationGaps()) return "INCOMPLETE";
        HopperStats mainA = hoppers.get(MAIN_CLOCK_A), mainB = hoppers.get(MAIN_CLOCK_B);
        return mainA.transitions > 0 && mainB.transitions > 0 ? "PASS" : "FAIL";
    }

    private String clockStatus() {
        if (phase.equals("verify")) return "NOT_OBSERVED_IN_VERIFY_PHASE";
        if (hasClockObservationGaps()) return "INCOMPLETE_CLOCK_CHUNK_UNLOADED_OR_NOT_TICKING";
        HopperStats mainA = hoppers.get(MAIN_CLOCK_A), mainB = hoppers.get(MAIN_CLOCK_B);
        return mainA.transitions > 0 && mainB.transitions > 0 ? "PASS" : "FAIL_CONDITIONAL_CLOCK_NO_TRANSITIONS";
    }

    private boolean hasClockObservationGaps() {
        return hoppers.values().stream().anyMatch(HopperStats::hasGaps);
    }

    private Map<String, Object> hopperMetrics() {
        var result = new LinkedHashMap<String, Object>();
        for (BlockPos pos : HOPPERS) result.put(pos.toShortString(), hoppers.get(pos).asMap());
        return result;
    }

    private Map<String, Object> baseReport(MinecraftServer server, ServerLevel level) {
        var report = new LinkedHashMap<String, Object>();
        report.put("phase", phase);
        report.put("world", "orb-generator-snapshot-world");
        report.put("server_ticks", server == null ? -1 : server.getTickCount());
        report.put("game_time_start", startGameTime);
        report.put("game_time_end", level == null ? endGameTime : level.getGameTime());
        report.put("game_time_elapsed", level == null ? endGameTime - startGameTime : level.getGameTime() - startGameTime);
        report.put("server_ticks_observed_in_phase", observedTicks);
        report.put("probe_forced_chunks_released", forcedByProbe.isEmpty());
        return report;
    }

    private void writeReport(Map<String, Object> report) {
        try {
            String fallback = ".tools/orb-generator-lifecycle/" + (phase.isEmpty() ? "invalid" : phase) + ".json";
            Path output = Path.of(System.getProperty(REPORT_PROPERTY, fallback));
            Files.createDirectories(output.toAbsolutePath().getParent());
            Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception problem) {
            throw new RuntimeException("could not write orb lifecycle report", problem);
        }
    }

    private static int boundedTicks() {
        int ticks = Integer.getInteger(TICKS_PROPERTY, 12_000);
        if (ticks < 1_000 || ticks > 50_000) throw new IllegalArgumentException("lifecycle ticks outside 1000..50000");
        return ticks;
    }

    private static List<Long> chunks() {
        var result = new ArrayList<Long>();
        for (int x = -38; x <= -36; x++) for (int z = 87; z <= 89; z++) result.add(ChunkPos.pack(x, z));
        return List.copyOf(result);
    }

    private record ItemCounts(int ballEntities, int ballContainers, int suspensionEntities,
            int suspensionContainers, int loadedChunks) {
        int balls() { return ballEntities + ballContainers; }
        int suspensions() { return suspensionEntities + suspensionContainers; }
    }

    private static final class HopperStats {
        int sampledTicks, chunkTickingTicks, blocksTickingTicks, entitiesTickingTicks;
        int unloadedTicks, blocksNotTickingTicks, missingHopperTicks, enabledTicks, transitions;
        Boolean previousEnabled;
        void reset() {
            sampledTicks = chunkTickingTicks = blocksTickingTicks = entitiesTickingTicks = 0;
            unloadedTicks = blocksNotTickingTicks = missingHopperTicks = enabledTicks = transitions = 0;
            previousEnabled = null;
        }
        boolean hasGaps() { return unloadedTicks > 0 || blocksNotTickingTicks > 0 || missingHopperTicks > 0; }
        Map<String, Object> asMap() {
            return Map.ofEntries(Map.entry("sampled_ticks", sampledTicks),
                    Map.entry("chunk_ticking_ticks", chunkTickingTicks),
                    Map.entry("blocks_ticking_ticks", blocksTickingTicks),
                    Map.entry("entities_ticking_ticks", entitiesTickingTicks),
                    Map.entry("chunk_unloaded_ticks", unloadedTicks),
                    Map.entry("blocks_not_ticking_ticks", blocksNotTickingTicks),
                    Map.entry("missing_hopper_ticks", missingHopperTicks),
                    Map.entry("enabled_ticks", enabledTicks), Map.entry("transitions", transitions));
        }
    }
}
