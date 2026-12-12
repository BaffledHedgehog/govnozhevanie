package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Bounded native and detached sun/moon overlay checks; restores its two temporary blocks. */
public final class PhantomLightProbe implements ModInitializer {
    private static final BlockPos SOURCE = new BlockPos(8, 300, 8);
    private static final BlockPos POINT = new BlockPos(8, 200, 8);
    private static final BlockPos LAMP = POINT.below();
    private static final int MAX_TICKS = 1200;

    private final Set<String> checks = new LinkedHashSet<>();
    private final Map<String, Object> metrics = new LinkedHashMap<>();
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final Set<Long> forcedByProbe = new LinkedHashSet<>();
    private ServerLevel level;
    private boolean wasForced;
    private boolean lampPaid;
    private boolean finished;
    private boolean cleaned;
    private int ticks;
    private int stage;
    private int baselineJobs;
    private int nativeBlockBefore;
    private int nativeSkyBefore;
    private ExecutorService detachedWorker;
    private Future<DetachedResult> detached;
    private String error = "";

    private record DetachedResult(List<String> failures, Map<String, Object> metrics) {}

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> start(server));
        ServerTickEvents.START_LEVEL_TICK.register(world -> {
            // Native tickTime runs after START_LEVEL_TICK. The real copper
            // reservation runs later, at the incremented time; stamp that tick.
            if (world == level && lampPaid)
                ElectricLamps.state(level).lamps.put(LAMP.asLong(), level.getGameTime() + 1);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (finished || level == null) return;
            try {
                if (++ticks > MAX_TICKS) throw new AssertionError("phantom light probe timeout at stage " + stage
                        + " sky=" + ElectricLamps.skyLight(level.getLightEngine(), POINT)
                        + " dark=" + ElectricLamps.darkness(level.getLightEngine(), POINT)
                        + " lamp=" + ElectricLamps.rawLight(level.getLightEngine(), LAMP));
                tick();
            } catch (Throwable failure) {
                failure.printStackTrace();
                finish(failure);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!finished) finish(new AssertionError("server stopped before phantom light probe completed"));
        });
    }

    private void start(MinecraftServer server) {
        level = server.overworld();
        long fixtureChunk = ChunkPos.pack(0, 0);
        wasForced = level.getForceLoadedChunks().contains(fixtureChunk);
        if (!wasForced) {
            level.setChunkForced(0, 0, true);
            forcedByProbe.add(fixtureChunk);
        }
        level.getChunk(0, 0);
    }

    private void tick() throws Exception {
        if (ticks == 20 && stage == 0) {
            setup();
            return;
        }
        var state = ElectricLamps.state(level);
        if (stage == 1 && jobFinished(state) && ElectricLamps.skyLight(level.getLightEngine(), POINT) == 64) {
            require(level.getBrightness(LightLayer.SKY, POINT) == 15,
                    "sun field reaches the point 100 blocks below and composes into sky brightness");
            require(packetValue(new ClientboundLightUpdatePacketData(ChunkPos.containing(POINT), level.getLightEngine(), null, null), POINT, LightLayer.SKY) == 15,
                    "sun sky field is encoded in the outgoing native light packet");
            require(level.getBrightness(LightLayer.BLOCK, POINT) == 15
                            && ElectricLamps.composed(level.getLightEngine(), POINT, LightLayer.BLOCK, nativeBlockBefore) == 15,
                    "sunlight also provides full-strength block illumination at night");
            require(level.getLightEngine().getLayerListener(LightLayer.BLOCK).getLightValue(POINT) == nativeBlockBefore,
                    "sun block-light presentation leaves native block storage unchanged");
            require(packetValue(new ClientboundLightUpdatePacketData(ChunkPos.containing(POINT), level.getLightEngine(), null, null), POINT, LightLayer.BLOCK) == 15,
                    "sun block-light presentation is encoded in the outgoing native packet");
            metrics.put("sun_field_at_100_down", ElectricLamps.skyLight(level.getLightEngine(), POINT));
            baselineJobs = state.completedJobs;
            set(SOURCE, Content.MOON_BLOCK.defaultBlockState());
            stage = 2;
            return;
        }
        if (stage == 2 && jobFinishedAfter(state, baselineJobs)
                && ElectricLamps.darkness(level.getLightEngine(), POINT) == 80) {
            require(ElectricLamps.rawLight(level.getLightEngine(), POINT) == 0,
                    "moon does not add block light");
            require(level.getLightEngine().getLayerListener(LightLayer.BLOCK).getLightValue(POINT) == 0,
                    "native block light stays zero under moon darkness");
            require(ElectricLamps.composed(level.getLightEngine(), POINT, LightLayer.BLOCK, 0) == 0
                            && ElectricLamps.composed(level.getLightEngine(), POINT, LightLayer.SKY, nativeSkyBefore) == 0,
                    "strength 80 moon darkness subtracts both native light channels");
            var moonPacket = new ClientboundLightUpdatePacketData(ChunkPos.containing(POINT), level.getLightEngine(), null, null);
            require(packetValue(moonPacket, POINT, LightLayer.BLOCK) == 0
                            && packetValue(moonPacket, POINT, LightLayer.SKY) == 0,
                    "moon darkness is subtracted from both outgoing native packet channels");
            metrics.put("moon_darkness_at_100_down", ElectricLamps.darkness(level.getLightEngine(), POINT));
            long epoch = state.sourceEpoch;
            state.indexExtendedBlocks(level.getChunk(0, 0));
            require(state.sourceEpoch == epoch,
                    "reindexing unchanged moon chunk preserves the in-flight source epoch");
            state.notices.clear();
            ElectricLamps.chunkSent(level, ChunkPos.containing(POINT));
            require(state.notices.containsKey(ChunkPos.containing(POINT).pack()),
                    "full chunk delivery restores darkness even after an earlier notice was dropped");
            baselineJobs = state.completedJobs;
            set(LAMP, Content.ELECTRIC_LAMP.defaultBlockState());
            ElectricLamps.found(level, LAMP);
            lampPaid = true;
            stage = 3;
            return;
        }
        if (stage == 3 && jobFinishedAfter(state, baselineJobs)
                && ElectricLamps.rawLight(level.getLightEngine(), LAMP) == LampLightField.SOURCE_LEVEL) {
            int rawAtPoint = ElectricLamps.rawLight(level.getLightEngine(), POINT);
            require(rawAtPoint > ElectricLamps.darkness(level.getLightEngine(), POINT),
                    "unclamped +200 lamp field overpowers moon darkness");
            require(level.getBrightness(LightLayer.BLOCK, POINT) == 15,
                    "positive block light wins after moon subtraction and client clamp");
            require(packetValue(new ClientboundLightUpdatePacketData(ChunkPos.containing(POINT), level.getLightEngine(), null, null), POINT, LightLayer.BLOCK) == 15,
                    "unclamped lamp strength is applied before moon subtraction in block packets");
            metrics.put("lamp_field_at_point", rawAtPoint);
            lampPaid = false;
            baselineJobs = state.completedJobs;
            stage = 4;
            return;
        }
        if (stage == 4 && jobFinishedAfter(state, baselineJobs)
                && ElectricLamps.rawLight(level.getLightEngine(), POINT) == 0
                && ElectricLamps.darkness(level.getLightEngine(), POINT) == 80
                && level.getLightEngine().getLayerListener(LightLayer.BLOCK).getLightValue(POINT) == nativeBlockBefore) {
            require(level.getBrightness(LightLayer.BLOCK, POINT) == 0
                            && level.getBrightness(LightLayer.SKY, POINT) == 0,
                    "turning the lamp off restores darkness in both composed channels");
            require(level.getLightEngine().getLayerListener(LightLayer.BLOCK).getLightValue(POINT) == nativeBlockBefore,
                    "lamp overlay leaves native block light unchanged");
            baselineJobs = state.completedJobs;
            set(SOURCE, Blocks.AIR.defaultBlockState());
            stage = 5;
            return;
        }
        if (stage == 5 && ElectricLamps.darkness(level.getLightEngine(), POINT) == 0
                && ElectricLamps.skyLight(level.getLightEngine(), POINT) == 0
                && ElectricLamps.rawLight(level.getLightEngine(), POINT) == 0) {
            require(level.getLightEngine().getLayerListener(LightLayer.BLOCK).getLightValue(POINT) == nativeBlockBefore
                            && level.getLightEngine().getLayerListener(LightLayer.SKY).getLightValue(POINT) == nativeSkyBefore,
                    "removing the moon restores the original native block and sky fields");
            require(level.getBrightness(LightLayer.BLOCK, POINT) == nativeBlockBefore
                            && level.getBrightness(LightLayer.SKY, POINT) == nativeSkyBefore,
                    "removing the moon restores native composed brightness");
            var restoredPacket = new ClientboundLightUpdatePacketData(ChunkPos.containing(POINT), level.getLightEngine(), null, null);
            require(packetValue(restoredPacket, POINT, LightLayer.BLOCK) == nativeBlockBefore
                            && packetValue(restoredPacket, POINT, LightLayer.SKY) == nativeSkyBefore,
                    "removing the moon restores native packet channels");
            require(detached != null && detached.isDone(), "detached falloff checks completed");
            var result = detached.get();
            require(result.failures().isEmpty(), "detached sun/moon radius and free-down checks: " + result.failures());
            metrics.putAll(result.metrics());
            cleanup();
            finish(null);
        }
    }

    private void setup() {
        require(level.dimensionType().hasSkyLight(), "fixture overworld has native skylight");
        for (var pos : List.of(SOURCE, POINT, LAMP)) {
            var block = level.getBlockState(pos);
            require(block.isAir() && level.getBlockEntity(pos) == null,
                    "temporary fixture position is original air with no block entity: " + pos);
            originals.put(pos, block);
        }
        nativeBlockBefore = level.getLightEngine().getLayerListener(LightLayer.BLOCK).getLightValue(POINT);
        nativeSkyBefore = level.getLightEngine().getLayerListener(LightLayer.SKY).getLightValue(POINT);
        require(nativeBlockBefore == 0, "native block light starts at zero at the sample point");
        metrics.put("native_sky_before", nativeSkyBefore);

        var sections = level.getChunkSource().getChunkNow(0, 0).getSections();
        var prototype = sections[sections.length - 1].getStates().copy();
        detachedWorker = Executors.newSingleThreadExecutor(task -> {
            var worker = new Thread(task, "gv2-phantom-light-check");
            worker.setDaemon(true);
            worker.setPriority(Thread.MIN_PRIORITY);
            return worker;
        });
        detached = detachedWorker.submit(() -> detachedChecks(prototype));

        baselineJobs = ElectricLamps.state(level).completedJobs;
        set(SOURCE, Content.SUN_BLOCK.defaultBlockState());
        stage = 1;
    }

    private static DetachedResult detachedChecks(PalettedContainer<BlockState> prototype) {
        var sections = new HashMap<Long, PalettedContainer<BlockState>>();
        for (int sx = 0; sx <= 4; sx++) for (int sy = 6; sy <= 18; sy++) {
            var states = prototype.copy();
            fill(states, Blocks.AIR.defaultBlockState());
            sections.put(SectionPos.asLong(sx, sy, 0), states);
        }
        var source = new BlockPos(8, 300, 8);
        var point = new BlockPos(8, 100, 8);
        var snapshot = new LampLightField.Snapshot(Map.copyOf(sections), List.of(), List.of(source), List.of(source), 0, 319);
        var result = LampLightField.solve(snapshot, () -> false);
        var failures = new ArrayList<String>();
        check(failures, "sun-free-down-200", field(result.skyLevels(), new BlockPos(8, 100, 8)) == 64);
        check(failures, "moon-free-down-200", field(result.darkness(), point) == 80);
        check(failures, "sun-horizontal-63", field(result.skyLevels(), new BlockPos(71, 100, 8)) == 1);
        check(failures, "sun-horizontal-64", field(result.skyLevels(), new BlockPos(72, 100, 8)) == 0);
        check(failures, "moon-horizontal-63", field(result.darkness(), new BlockPos(71, 100, 8)) == 2);
        check(failures, "moon-horizontal-64", field(result.darkness(), new BlockPos(72, 100, 8)) == 0);
        return new DetachedResult(List.copyOf(failures), Map.of("detached_visited", result.visited(),
                "detached_solve_ms", result.elapsedNanos() / 1e6));
    }

    private boolean jobFinished(ElectricLamps.State state) {
        return state.completedJobs > baselineJobs && state.builder == null && state.future == null && !state.dirty;
    }

    private boolean jobFinishedAfter(ElectricLamps.State state, int oldJobs) {
        return state.completedJobs > oldJobs && state.builder == null && state.future == null && !state.dirty;
    }

    private void set(BlockPos pos, BlockState next) {
        level.setBlock(pos, next, 3);
    }

    private static int field(Map<Long, byte[]> values, BlockPos pos) {
        var section = values.get(SectionPos.asLong(pos));
        if (section == null) return 0;
        int index = ((pos.getY() & 15) << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15);
        return Byte.toUnsignedInt(section[index]);
    }

    private int packetValue(ClientboundLightUpdatePacketData data, BlockPos pos, LightLayer layer) {
        var mask = layer == LightLayer.BLOCK ? data.blockYMask() : data.skyYMask();
        if (!mask.get((pos.getY() >> 4) - level.getLightEngine().getMinLightSection())) return 0;
        var updates = layer == LightLayer.BLOCK ? data.blockUpdates() : data.skyUpdates();
        int bit = (pos.getY() >> 4) - level.getLightEngine().getMinLightSection();
        int ordinal = mask.get(0, bit).cardinality();
        int cell = ((pos.getY() & 15) << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15);
        return (updates.get(ordinal)[cell >> 1] >>> ((cell & 1) * 4)) & 15;
    }

    private static void fill(PalettedContainer<BlockState> states, BlockState value) {
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) states.set(x, y, z, value);
    }

    private void require(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
        checks.add(name);
    }

    private static void check(List<String> failures, String name, boolean passed) {
        if (!passed) failures.add(name);
    }

    private void cleanup() {
        if (cleaned) return;
        cleaned = true;
        lampPaid = false;
        for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        for (long key : forcedByProbe) level.setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), false);
        if (detachedWorker != null) detachedWorker.shutdownNow();
    }

    private void finish(Throwable failure) {
        if (finished) return;
        finished = true;
        if (failure != null) error = failure.toString();
        try {
            cleanup();
            var report = new LinkedHashMap<String, Object>();
            report.put("status", error.isEmpty() ? "PASS" : "FAIL");
            report.put("checks", checks);
            report.put("metrics", metrics);
            report.put("error", error);
            report.put("ticks", ticks);
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception outputFailure) {
            outputFailure.printStackTrace();
        }
    }
}
