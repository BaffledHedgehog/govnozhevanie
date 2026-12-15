package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Observes the copied native orb generator and its saved block ticks. */
public final class OrbGeneratorSnapshotProbe implements ModInitializer {
    private static final int RUN_TICKS = 125_000;
    private static final int NORMAL_WARMUP_TICKS = 100;
    private static final int SNAPSHOT_X = -592, SNAPSHOT_Y = 65, SNAPSHOT_Z = 1420;
    private static final BlockPos DROP_A = new BlockPos(-592, 65, 1415);
    private static final BlockPos DROP_B = new BlockPos(-592, 65, 1425);
    private static final BlockPos MAIN_CLOCK_A = new BlockPos(-600, 63, 1421);
    private static final BlockPos MAIN_CLOCK_B = new BlockPos(-600, 63, 1422);
    private static final BlockPos INTAKE_HOPPER_A = new BlockPos(-592, 64, 1417);
    private static final BlockPos INTAKE_HOPPER_B = new BlockPos(-592, 64, 1423);
    private static final List<BlockPos> HOPPERS = List.of(MAIN_CLOCK_A, MAIN_CLOCK_B,
            INTAKE_HOPPER_A, INTAKE_HOPPER_B);
    private static final AABB AREA = new AABB(-610, 48, 1398, -578, 80, 1440);
    private static final List<Long> CHUNKS = chunks();

    private final List<Long> forced = new ArrayList<>();
    private final List<Map<String, Object>> samples = new ArrayList<>();
    private final Map<BlockPos, Boolean> previousEnabled = new LinkedHashMap<>();
    private final Map<BlockPos, Integer> transitions = new LinkedHashMap<>();
    private final Map<BlockPos, Integer> enabledTicks = new LinkedHashMap<>();
    private final Map<UUID, Integer> lastAge = new LinkedHashMap<>();
    private final Set<UUID> observedBallEntities = new java.util.HashSet<>();
    private final List<Map<String, Object>> ageResets = new ArrayList<>();
    private ServerLevel level;
    private boolean chunksForced, ballsStarted, sprintStarted, finished;
    private int serverTicks, entityTickWarmup, normalBallWarmup, sprintTicks;
    private int maximumBallAge, sameEntityAgeResets;
    private long sprintStartGameTime;
    private String failure = "";

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> level = server.overworld());
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!finished) finish(server, "server stopped before the snapshot probe completed");
        });
    }

    private void tick(MinecraftServer server) {
        if (finished || level == null) return;
        try {
            serverTicks++;
            if (!chunksForced) forceSnapshotChunks();
            if (!allSnapshotChunksEntityTicking()) {
                entityTickWarmup = 0;
                if (serverTicks > 1200) throw new AssertionError("snapshot chunks never became entity-ticking");
                return;
            }
            if (entityTickWarmup < NORMAL_WARMUP_TICKS) {
                entityTickWarmup++;
                return;
            }
            if (!ballsStarted) {
                startBallsFromNativeDroppers();
                ballsStarted = true;
                return;
            }
            observeNativeState();
            if (!sprintStarted) {
                if (++normalBallWarmup < NORMAL_WARMUP_TICKS) return;
                sprintStarted = true;
                sprintStartGameTime = level.getGameTime();
                server.tickRateManager().requestGameToSprint(RUN_TICKS);
                return;
            }

            sprintTicks++;
            if (sprintTicks % 500 == 0) samples.add(sample());
            if (sprintTicks >= RUN_TICKS) finish(server, null);
        } catch (Throwable problem) {
            finish(server, problem.toString());
            problem.printStackTrace();
        }
    }

    private void forceSnapshotChunks() {
        for (long key : CHUNKS) {
            int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
            if (!level.getForceLoadedChunks().contains(key)) {
                level.setChunkForced(x, z, true);
                forced.add(key);
            }
            level.getChunk(x, z);
        }
        validateNativeChambers();
        chunksForced = true;
    }

    private void validateNativeChambers() {
        for (int z : List.of(1417, 1423)) {
            var slab = level.getBlockState(new BlockPos(-592, 65, z));
            if (!slab.is(Blocks.OAK_SLAB) || slab.getValue(SlabBlock.TYPE) != SlabType.BOTTOM
                    || !slab.getValue(BlockStateProperties.WATERLOGGED))
                throw new AssertionError("saved waterlogged bottom slab chamber missing at -592,65," + z + ": " + slab);
        }
    }

    private boolean allSnapshotChunksEntityTicking() {
        for (long key : CHUNKS) {
            int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
            if (!level.isPositionEntityTicking(new BlockPos(x * 16 + 8, SNAPSHOT_Y, z * 16 + 8))) return false;
        }
        return true;
    }

    private void startBallsFromNativeDroppers() {
        int existing = countBallItems();
        if (existing != 0) throw new AssertionError("snapshot already contains " + existing + " obscene balls");
        dispense(DROP_A);
        dispense(DROP_B);
        if (countBallItems() != 2) throw new AssertionError("native default dispenser behavior did not create exactly two balls");
    }

    private void dispense(BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!state.is(Blocks.DROPPER)) throw new AssertionError("native dropper missing at " + pos + ": " + state);
        if (!(level.getBlockEntity(pos) instanceof DispenserBlockEntity blockEntity))
            throw new AssertionError("native dropper block entity missing at " + pos);
        new DefaultDispenseItemBehavior().dispense(
                new BlockSource(level, pos, state, blockEntity), new ItemStack(Content.OBSCENE_BALL));
    }

    private void observeNativeState() {
        for (BlockPos hopper : HOPPERS) observeHopper(hopper);
        for (var item : level.getEntitiesOfClass(ItemEntity.class, AREA)) {
            if (!item.getItem().is(Content.OBSCENE_BALL)) continue;
            observedBallEntities.add(item.getUUID());
            Integer previous = lastAge.put(item.getUUID(), item.getAge());
            if (previous != null && item.getAge() < previous) {
                sameEntityAgeResets++;
                if (ageResets.size() < 32) ageResets.add(Map.of("game_time", level.getGameTime(),
                        "entity", item.getUUID().toString(), "before", previous, "after", item.getAge()));
            }
            maximumBallAge = Math.max(maximumBallAge, item.getAge());
        }
    }

    private void observeHopper(BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!state.is(Blocks.HOPPER)) throw new AssertionError("native clock hopper missing at " + pos);
        boolean enabled = state.getValue(HopperBlock.ENABLED);
        Boolean previous = previousEnabled.put(pos, enabled);
        if (previous != null && previous != enabled) transitions.merge(pos, 1, Integer::sum);
        if (enabled) enabledTicks.merge(pos, 1, Integer::sum);
    }

    private Map<String, Object> sample() {
        int entityBalls = 0, entitySuspensions = 0, entityMaxAge = 0;
        var ballEntities = new ArrayList<Map<String, Object>>();
        for (var item : level.getEntitiesOfClass(ItemEntity.class, AREA)) {
            if (item.getItem().is(Content.OBSCENE_BALL)) {
                entityBalls += item.getItem().getCount();
                entityMaxAge = Math.max(entityMaxAge, item.getAge());
                ballEntities.add(Map.of("uuid", item.getUUID().toString(), "count", item.getItem().getCount(),
                        "age", item.getAge(), "position", item.position().toString()));
            } else if (item.getItem().is(Content.DRILLING_SUSPENSION)) {
                entitySuspensions += item.getItem().getCount();
            }
        }
        int containerBalls = 0, containerSuspensions = 0;
        for (long key : CHUNKS) {
            var chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
            if (chunk == null) continue;
            for (var blockEntity : chunk.getBlockEntities().values()) if (blockEntity instanceof Container container) {
                for (int slot = 0; slot < container.getContainerSize(); slot++) {
                    var stack = container.getItem(slot);
                    if (stack.is(Content.OBSCENE_BALL)) containerBalls += stack.getCount();
                    if (stack.is(Content.DRILLING_SUSPENSION)) containerSuspensions += stack.getCount();
                }
            }
        }
        return Map.ofEntries(
                Map.entry("sprint_tick", sprintTicks), Map.entry("game_time", level.getGameTime()),
                Map.entry("entity_ticking_chunks", countTickingChunks()),
                Map.entry("ball_entities", entityBalls), Map.entry("ball_container_items", containerBalls),
                Map.entry("total_ball_items", entityBalls + containerBalls),
                Map.entry("ball_entity_ages", ballEntities), Map.entry("entity_max_age", entityMaxAge),
                Map.entry("suspension_entities", entitySuspensions), Map.entry("suspension_container_items", containerSuspensions),
                Map.entry("total_suspensions", entitySuspensions + containerSuspensions),
                Map.entry("main_clock_a", hopperSample(MAIN_CLOCK_A)), Map.entry("main_clock_b", hopperSample(MAIN_CLOCK_B)),
                Map.entry("chamber_hopper_a", hopperSample(INTAKE_HOPPER_A)),
                Map.entry("chamber_hopper_b", hopperSample(INTAKE_HOPPER_B)),
                Map.entry("main_clock_a_enabled_ticks", enabledTicks.getOrDefault(MAIN_CLOCK_A, 0)),
                Map.entry("main_clock_b_enabled_ticks", enabledTicks.getOrDefault(MAIN_CLOCK_B, 0)),
                Map.entry("main_clock_a_transitions", transitions.getOrDefault(MAIN_CLOCK_A, 0)),
                Map.entry("main_clock_b_transitions", transitions.getOrDefault(MAIN_CLOCK_B, 0)),
                Map.entry("chamber_a_enabled_ticks", enabledTicks.getOrDefault(INTAKE_HOPPER_A, 0)),
                Map.entry("chamber_b_enabled_ticks", enabledTicks.getOrDefault(INTAKE_HOPPER_B, 0)),
                Map.entry("chamber_a_transitions", transitions.getOrDefault(INTAKE_HOPPER_A, 0)),
                Map.entry("chamber_b_transitions", transitions.getOrDefault(INTAKE_HOPPER_B, 0)));
    }

    private Map<String, Object> hopperSample(BlockPos pos) {
        var state = level.getBlockState(pos);
        var contents = new ArrayList<Map<String, Object>>();
        if (level.getBlockEntity(pos) instanceof HopperBlockEntity hopper) {
            for (int slot = 0; slot < hopper.getContainerSize(); slot++) {
                var stack = hopper.getItem(slot);
                if (!stack.isEmpty()) contents.add(Map.of("slot", slot, "item", stack.getItem().toString(), "count", stack.getCount()));
            }
        }
        return Map.of("position", pos.toShortString(), "enabled", state.is(Blocks.HOPPER) && state.getValue(HopperBlock.ENABLED),
                "contents", contents);
    }

    private int countTickingChunks() {
        int count = 0;
        for (long key : CHUNKS) {
            int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
            if (level.isPositionEntityTicking(new BlockPos(x * 16 + 8, SNAPSHOT_Y, z * 16 + 8))) count++;
        }
        return count;
    }

    private int countBallItems() {
        int count = 0;
        for (var item : level.getEntitiesOfClass(ItemEntity.class, AREA))
            if (item.getItem().is(Content.OBSCENE_BALL)) count += item.getItem().getCount();
        for (long key : CHUNKS) {
            var chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
            if (chunk == null) continue;
            for (var blockEntity : chunk.getBlockEntities().values()) if (blockEntity instanceof Container container)
                for (int slot = 0; slot < container.getContainerSize(); slot++) {
                    var stack = container.getItem(slot);
                    if (stack.is(Content.OBSCENE_BALL)) count += stack.getCount();
                }
        }
        return count;
    }

    private void finish(MinecraftServer server, String error) {
        if (finished) return;
        finished = true;
        failure = error == null ? "" : error;
        int tickingChunksAtFinish = level == null ? 0 : countTickingChunks();
        if (server != null) server.tickRateManager().stopSprinting();
        if (level != null) for (long key : forced)
            level.setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), false);

        var checks = new ArrayList<String>();
        var failures = new ArrayList<String>();
        if (!failure.isEmpty()) failures.add(failure);
        if (entityTickWarmup != NORMAL_WARMUP_TICKS || tickingChunksAtFinish != CHUNKS.size())
            failures.add("not all nine snapshot chunks remained entity-ticking through the run");
        if (normalBallWarmup != NORMAL_WARMUP_TICKS || sprintTicks != RUN_TICKS)
            failures.add("normal warmup or accelerated tick count ended early");
        if (transitions.getOrDefault(MAIN_CLOCK_A, 0) <= 0 || enabledTicks.getOrDefault(MAIN_CLOCK_A, 0) <= 0
                || transitions.getOrDefault(MAIN_CLOCK_B, 0) <= 0 || enabledTicks.getOrDefault(MAIN_CLOCK_B, 0) <= 0)
            failures.add("one or both Etho clock hoppers did not transition and unlock");
        if (!samples.stream().allMatch(s -> ((Number)s.get("total_ball_items")).intValue() == 2))
            failures.add("the two ball items were not conserved at every 500-tick sample");
        if (failure.isEmpty() && entityTickWarmup == NORMAL_WARMUP_TICKS && tickingChunksAtFinish == CHUNKS.size())
            checks.add("all nine snapshot chunks entity-ticked before and through the accelerated run");
        if (sprintTicks == RUN_TICKS) checks.add("completed " + RUN_TICKS + " server ticks after " + NORMAL_WARMUP_TICKS + " normal ball ticks");
        if (transitions.getOrDefault(MAIN_CLOCK_A, 0) > 0 && enabledTicks.getOrDefault(MAIN_CLOCK_A, 0) > 0
                && transitions.getOrDefault(MAIN_CLOCK_B, 0) > 0 && enabledTicks.getOrDefault(MAIN_CLOCK_B, 0) > 0)
            checks.add("both Etho clock hoppers changed state and unlocked");
        if (samples.stream().allMatch(s -> ((Number)s.get("total_ball_items")).intValue() == 2))
            checks.add("two ball items conserved at every 500-tick sample");

        var report = new LinkedHashMap<String, Object>();
        report.put("status", failures.isEmpty() ? "PASS" : "FAIL");
        report.put("error", failure);
        report.put("checks", checks);
        report.put("failures", failures);
        report.put("requested_sprint_ticks", RUN_TICKS);
        report.put("observed_sprint_ticks", sprintTicks);
        report.put("native_ticks_before_sprint", normalBallWarmup);
        report.put("entity_tick_warmup_ticks", entityTickWarmup);
        report.put("sprint_start_game_time", sprintStartGameTime);
        report.put("sprint_end_game_time", level == null ? -1 : level.getGameTime());
        report.put("entity_ticking_chunks_at_finish", tickingChunksAtFinish);
        report.put("main_clock_a_transitions", transitions.getOrDefault(MAIN_CLOCK_A, 0));
        report.put("main_clock_b_transitions", transitions.getOrDefault(MAIN_CLOCK_B, 0));
        report.put("main_clock_a_enabled_ticks", enabledTicks.getOrDefault(MAIN_CLOCK_A, 0));
        report.put("main_clock_b_enabled_ticks", enabledTicks.getOrDefault(MAIN_CLOCK_B, 0));
        report.put("maximum_ball_age", maximumBallAge);
        report.put("distinct_ball_entities_observed", observedBallEntities.size());
        report.put("same_entity_age_resets", sameEntityAgeResets);
        report.put("age_reset_events", ageResets);
        report.put("samples", samples);
        if (server != null) report.put("server_tick_count", server.getTickCount());
        try {
            Path output = Path.of(System.getProperty("gv2.orbSnapshotReport",
                    ".tools/orb-generator-snapshot/report.json"));
            Files.createDirectories(output.toAbsolutePath().getParent());
            Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception problem) {
            throw new RuntimeException("could not write orb generator snapshot report", problem);
        }
        System.out.println("GV2_ORB_GENERATOR_SNAPSHOT " + report.get("status") + " " + report);
        if (error != null) throw new RuntimeException(error);
    }

    private static List<Long> chunks() {
        var result = new ArrayList<Long>();
        for (int x = -38; x <= -36; x++) for (int z = 87; z <= 89; z++) result.add(ChunkPos.pack(x, z));
        return List.copyOf(result);
    }
}
