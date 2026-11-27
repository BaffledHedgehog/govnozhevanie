package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.ticks.LevelChunkTicks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Temporary server-only probe for drill-owned chunk-ticket discovery and restart restore. */
public final class LivingDrillChunksProbe implements ModInitializer {
    private static final int CHUNK_X = 18000, CHUNK_Z = 19000, ORE_Y = 280;
    private static final ChunkPos LEFT = new ChunkPos(CHUNK_X, CHUNK_Z);
    private static final ChunkPos RIGHT = new ChunkPos(CHUNK_X + 1, CHUNK_Z);
    private static final int PATCH_CHUNKS = 7;
    private static final List<ChunkPos> PATCH_CHUNK_POSITIONS = java.util.stream.IntStream.range(0, PATCH_CHUNKS)
            .mapToObj(offset -> new ChunkPos(CHUNK_X + offset, CHUNK_Z)).toList();
    private static final ChunkPos FRONTIER = PATCH_CHUNK_POSITIONS.getLast();
    private static final int START_X = CHUNK_X * 16 + 12, START_Z = CHUNK_Z * 16 + 8;
    private static final BlockPos FIRST_DRILL = new BlockPos(START_X, ORE_Y + 1, START_Z);
    private static final BlockPos SECOND_DRILL = new BlockPos(START_X + 1, ORE_Y + 1, START_Z);
    private static final long FIRST_OWNER = FIRST_DRILL.asLong(), SECOND_OWNER = SECOND_DRILL.asLong();
    private static final List<BlockPos> ORES = java.util.stream.IntStream.range(0, (PATCH_CHUNKS - 1) * 16 + 1)
            .mapToObj(i -> new BlockPos(START_X + i, ORE_Y, START_Z)).toList();
    private static final Path MARKER = Path.of("../.tools/living-drill-chunks-stage.json");
    private static final Path RESULT = Path.of("../.tools/living-drill-chunks-result.json");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> {
            var root = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize();
            if (!root.startsWith(Path.of("../.tools/mechanics-runtime").toAbsolutePath().normalize())) {
                System.err.println("GV2_LIVING_DRILL_CHUNKS skipped outside the isolated test world");
                return;
            }
            new Session(server).start();
        }));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final boolean restoreStage;
        private final Map<Long, Boolean> priorForced = new LinkedHashMap<>();
        private final List<String> checks = new ArrayList<>();
        private final List<String> failures = new ArrayList<>();
        private int ticks;
        private int stage;
        private boolean done;
        private boolean fixturePlaced;

        Session(MinecraftServer server) {
            this.server = server;
            this.level = server.overworld();
            this.restoreStage = Files.exists(MARKER);
            this.fixturePlaced = restoreStage;
            if (restoreStage) {
                try {
                    var saved = Files.readString(MARKER);
                    var originallyForced = new java.util.HashSet<Long>();
                    for (String key : saved.split(",")) if (!key.isBlank() && !key.equals("restore"))
                        originallyForced.add(Long.parseLong(key));
                    for (ChunkPos chunk : PATCH_CHUNK_POSITIONS)
                        priorForced.put(chunk.pack(), originallyForced.contains(chunk.pack()));
                } catch (Exception failure) { throw new IllegalStateException("invalid fixture marker", failure); }
            }
        }

        void start() {
            try {
                if (level.getMaxY() <= ORE_Y + 2) throw new ProbeFailure("fixture height outside build limits");
                ServerTickEvents.END_SERVER_TICK.register(this::tick);
                ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                    if (stopping == server && !done) {
                        fail("server stopped before probe completed");
                        finish(false, restoreStage);
                    }
                });
                if (restoreStage) {
                    stage = 10;
                    System.out.println("GV2_LIVING_DRILL_CHUNKS_STAGE RESTORE");
                } else {
                    for (ChunkPos chunk : PATCH_CHUNK_POSITIONS) force(chunk, true);
                    stage = 0;
                    System.out.println("GV2_LIVING_DRILL_CHUNKS_STAGE CREATE");
                }
            } catch (Throwable failure) {
                fail("probe preparation: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
                finish(false, restoreStage);
            }
        }

        void tick(MinecraftServer tickingServer) {
            if (done || tickingServer != server) return;
            if (++ticks > 1200) { fail("timed out after " + ticks + " ticks"); finish(false, restoreStage); return; }
            try {
                if (restoreStage) restore(); else create();
            } catch (Throwable failure) {
                fail(failure.getClass().getSimpleName() + ": " + failure.getMessage());
                finish(false, restoreStage);
            }
        }

        private void create() throws Exception {
            if (stage == 0) {
                if (PATCH_CHUNK_POSITIONS.stream().anyMatch(pos -> !loaded(pos))) return;
                guardAir();
                fixturePlaced = true;
                for (var ore : ORES) {
                    level.setBlock(ore, Content.ORE.defaultBlockState(), 3);
                    OreOrigins.markNatural(level, ore);
                }
                level.setBlock(FIRST_DRILL, Content.LIVING_DRILL.defaultBlockState(), 3);
                level.setBlock(SECOND_DRILL, Content.LIVING_DRILL.defaultBlockState(), 3);
                suppressDrillWakeups();
                for (ChunkPos chunk : PATCH_CHUNK_POSITIONS) if (!chunk.equals(LEFT)) restoreForce(chunk);
                stage = 1;
                return;
            }
            if (stage == 1) {
                if (level.getChunkSource().getChunkNow(FRONTIER.x(), FRONTIER.z()) != null) return;
                if (LivingDrillChunks.hasTicketForProbe(level, FRONTIER.pack())) {
                    fail("frontier ticket installed before the far patch chunk was observed missing");
                    finish(false, false);
                    return;
                }
                level.scheduleTick(FIRST_DRILL, Content.LIVING_DRILL, 1);
                level.scheduleTick(SECOND_DRILL, Content.LIVING_DRILL, 1);
                stage = 2;
                checks.add("far_patch_frontier_initially_unloaded");
                return;
            }
            if (stage == 2) {
                if (!LivingDrillChunks.hasDiscoveryLeaseForProbe(level, FIRST_OWNER, FRONTIER.pack())
                        && !LivingDrillChunks.hasDiscoveryLeaseForProbe(level, SECOND_OWNER, FRONTIER.pack())) return;
                checks.add("missing_frontier_requests_short_lease");
                stage = 3;
                return;
            }
            if (stage == 3) {
                if (!LivingDrillChunks.ownsChunkForProbe(level, FIRST_OWNER, LEFT.pack())
                        || !LivingDrillChunks.ownsChunkForProbe(level, FIRST_OWNER, RIGHT.pack())
                        || !LivingDrillChunks.ownsChunkForProbe(level, FIRST_OWNER, FRONTIER.pack())
                        || !LivingDrillChunks.ownsChunkForProbe(level, SECOND_OWNER, LEFT.pack())
                        || !LivingDrillChunks.ownsChunkForProbe(level, SECOND_OWNER, RIGHT.pack())) return;
                if (!LivingDrillChunks.hasTicketForProbe(level, LEFT.pack())
                        || !LivingDrillChunks.hasTicketForProbe(level, RIGHT.pack())
                        || !LivingDrillChunks.hasTicketForProbe(level, FRONTIER.pack())) return;
                if (!loaded(LEFT) || !loaded(RIGHT) || !loaded(FRONTIER)) return;
                checks.add("two_drills_own_the_valid_natural_patch_across_chunk_seams");
                var network = CopperNetworks.get(level);
                if (network != null && (network.data.tickets.contains(LEFT.pack()) || network.data.tickets.contains(RIGHT.pack())
                        || network.data.tickets.contains(FRONTIER.pack())))
                    throw new ProbeFailure("fixture region unexpectedly has copper network tickets");
                checks.add("no_copper_heart_or_core_ticket_in_fixture_chunks");
                level.setBlock(FIRST_DRILL, Blocks.AIR.defaultBlockState(), 3);
                stage = 4;
                return;
            }
            if (stage == 4) {
                if (LivingDrillChunks.ownsChunkForProbe(level, FIRST_OWNER, RIGHT.pack())) return;
                if (!LivingDrillChunks.ownsChunkForProbe(level, SECOND_OWNER, RIGHT.pack())
                        || !LivingDrillChunks.ownsChunkForProbe(level, SECOND_OWNER, FRONTIER.pack())
                        || !LivingDrillChunks.hasTicketForProbe(level, RIGHT.pack())
                        || !LivingDrillChunks.hasTicketForProbe(level, FRONTIER.pack())) return;
                checks.add("shared_ticket_survives_first_owner_removal");
                Files.createDirectories(MARKER.getParent());
                Files.writeString(MARKER, String.join(",", priorForced.entrySet().stream()
                        .filter(Map.Entry::getValue).map(entry -> Long.toString(entry.getKey())).toList()));
                for (ChunkPos chunk : PATCH_CHUNK_POSITIONS) restoreForce(chunk);
                writeResult("READY");
                done = true;
                System.out.println("GV2_LIVING_DRILL_CHUNKS_READY; stop cleanly and restart with the probe enabled");
            }
        }

        private void restore() throws Exception {
            if (stage == 10) {
                if (!loaded(LEFT) || !loaded(RIGHT) || !loaded(FRONTIER)) return;
                if (!LivingDrillChunks.ownsChunkForProbe(level, SECOND_OWNER, LEFT.pack())
                        || !LivingDrillChunks.ownsChunkForProbe(level, SECOND_OWNER, RIGHT.pack())
                        || !LivingDrillChunks.ownsChunkForProbe(level, SECOND_OWNER, FRONTIER.pack())) return;
                if (!LivingDrillChunks.hasTicketForProbe(level, LEFT.pack())
                        || !LivingDrillChunks.hasTicketForProbe(level, RIGHT.pack())
                        || !LivingDrillChunks.hasTicketForProbe(level, FRONTIER.pack())) return;
                if (LivingDrillChunks.ownsChunkForProbe(level, FIRST_OWNER, FRONTIER.pack()))
                    throw new ProbeFailure("removed drill owner restored after restart");
                checks.add("saved_owner_and_native_tickets_restored_after_restart");
                for (ChunkPos chunk : PATCH_CHUNK_POSITIONS) force(chunk, true);
                level.setBlock(SECOND_DRILL, Blocks.AIR.defaultBlockState(), 3);
                stage = 11;
                return;
            }
            if (stage == 11) {
                if (LivingDrillChunks.ownsChunkForProbe(level, SECOND_OWNER, FRONTIER.pack())
                        || LivingDrillChunks.hasTicketForProbe(level, LEFT.pack())
                        || LivingDrillChunks.hasTicketForProbe(level, RIGHT.pack())
                        || LivingDrillChunks.hasTicketForProbe(level, FRONTIER.pack())) return;
                checks.add("last_owner_removal_releases_tickets");
                for (var ore : ORES) level.setBlock(ore, Blocks.AIR.defaultBlockState(), 3);
                for (ChunkPos chunk : PATCH_CHUNK_POSITIONS) restoreForce(chunk);
                finish(true, true);
            }
        }

        private void guardAir() {
            for (var ore : ORES) if (!level.getBlockState(ore).isAir()) throw new ProbeFailure("fixture ore position is occupied: " + ore);
            if (!level.getBlockState(FIRST_DRILL).isAir() || !level.getBlockState(SECOND_DRILL).isAir())
                throw new ProbeFailure("fixture drill position is occupied");
        }

        private void suppressDrillWakeups() {
            var chunk = level.getChunkSource().getChunkNow(LEFT.x(), LEFT.z());
            if (chunk == null) throw new ProbeFailure("owner chunk unloaded during setup");
            var ticks = chunk.getBlockTicks();
            if (ticks instanceof LevelChunkTicks<?> scheduled)
                scheduled.removeIf(tick -> tick.type() == Content.LIVING_DRILL);
        }

        private boolean loaded(ChunkPos pos) { return level.getChunkSource().getChunkNow(pos.x(), pos.z()) != null; }

        private void force(ChunkPos pos, boolean forced) {
            priorForced.putIfAbsent(pos.pack(), level.getForceLoadedChunks().contains(pos.pack()));
            level.setChunkForced(pos.x(), pos.z(), forced);
        }

        private void restoreForce(ChunkPos pos) {
            boolean old = priorForced.getOrDefault(pos.pack(), false);
            level.setChunkForced(pos.x(), pos.z(), old);
        }

        private void fail(String message) { failures.add(message); System.err.println("GV2_LIVING_DRILL_CHUNKS_FAILURE " + message); }

        private void finish(boolean success, boolean cleanup) {
            if (done) return;
            done = true;
            if (cleanup || (!success && fixturePlaced)) {
                try {
                    for (ChunkPos chunk : PATCH_CHUNK_POSITIONS) force(chunk, true);
                    for (var ore : ORES) level.setBlock(ore, Blocks.AIR.defaultBlockState(), 3);
                    level.setBlock(FIRST_DRILL, Blocks.AIR.defaultBlockState(), 3);
                    level.setBlock(SECOND_DRILL, Blocks.AIR.defaultBlockState(), 3);
                    LivingDrillChunks.deactivate(level, FIRST_OWNER);
                    LivingDrillChunks.deactivate(level, SECOND_OWNER);
                    for (ChunkPos chunk : PATCH_CHUNK_POSITIONS) restoreForce(chunk);
                } catch (Throwable failure) { fail("fixture cleanup: " + failure.getMessage()); success = false; }
            } else {
                for (ChunkPos chunk : PATCH_CHUNK_POSITIONS) restoreForce(chunk);
            }
            if (restoreStage) {
                try { Files.deleteIfExists(MARKER); }
                catch (Exception failure) { fail("stage marker cleanup: " + failure.getMessage()); success = false; }
            }
            try { writeResult(success ? "PASS" : "FAIL"); }
            catch (Exception failure) { System.err.println("GV2_LIVING_DRILL_CHUNKS_RESULT_ERROR " + failure); }
            System.out.println("GV2_LIVING_DRILL_CHUNKS_RESULT " + (success && failures.isEmpty() ? "PASS" : "FAIL")
                    + " checks=" + checks + " failures=" + failures);
        }

        private void writeResult(String status) throws Exception {
            Files.createDirectories(RESULT.getParent());
            String json = "{\"status\":\"" + status + "\",\"checks\":" + encode(checks)
                    + ",\"failures\":" + encode(failures) + "}";
            Files.writeString(RESULT, json);
        }

        private String encode(List<String> values) {
            return "[" + String.join(",", values.stream().map(value -> "\"" + value.replace("\\", "\\\\")
                    .replace("\"", "\\\"") + "\"").toList()) + "]";
        }
    }

    private static final class ProbeFailure extends RuntimeException {
        ProbeFailure(String message) { super(message); }
    }
}
