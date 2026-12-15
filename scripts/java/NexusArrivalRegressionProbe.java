package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Replays saved Nexus profile 12 arrival in an isolated native test world. */
public final class NexusArrivalRegressionProbe implements ModInitializer {
    private MinecraftServer server;
    private NexusWorlds.World world;
    private CompletableFuture<BlockPos> arrival;
    private CompletableFuture<Void> diagnosticLoads;
    private String arrivalError = "";
    private com.google.gson.JsonArray collectedDiagnostics;
    private ServerLevel level;
    private NexusProfile profile;
    private NexusAtlasRules.Spec atlas;
    private Path report;
    private int ticks;
    private boolean done;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server) {
        if (done) return;
        try {
            if (this.server == null) {
                this.server = server;
                report = Path.of(System.getProperty("gv2.edgeReport"));
                prepare(server);
                write("RUNNING", "", null);
            }
            ticks++;
            if (diagnosticLoads != null) {
                if (!diagnosticLoads.isDone()) return;
                diagnosticLoads.join();
                collectedDiagnostics = candidateDiagnostics();
                for (ChunkPos position : candidateChunks())
                    level.getChunkSource().updateChunkForced(position, false);
                write("FAIL", arrivalError, null);
                done = true;
                return;
            }
            if (arrival.isDone()) {
                try {
                    BlockPos found = arrival.join();
                    write("PASS", "", found);
                } catch (CompletionException failure) {
                    Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                    arrivalError = cause.toString();
                    if (arrivalError.contains("No safe generated Nexus surface")) {
                        beginCandidateDiagnostics();
                        return;
                    }
                    write("FAIL", arrivalError, null);
                }
                done = true;
                return;
            }
            if (ticks % 200 == 0) write("RUNNING", "", null);
            if (ticks >= 1200) {
                write("FAIL", "NexusArrival future still pending after 1200 server ticks", null);
                done = true;
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            write("FAIL", failure.toString(), null);
            done = true;
        }
    }

    private void prepare(MinecraftServer server) throws Exception {
        Path sourcePath = Path.of(System.getProperty("gv2.arrivalSource"));
        JsonObject saved = JsonParser.parseString(Files.readString(sourcePath)).getAsJsonObject();
        profile = NexusProfile.read(saved.getAsJsonObject("profile"));
        if (profile.id() != 12 || profile.seed() != 22965963841633458L)
            throw new IllegalStateException("arrival fixture is not saved Nexus profile 12");
        var definitions = saved.getAsJsonArray("definitions").deepCopy();
        if (definitions.size() != 161) throw new IllegalStateException("saved profile 12 definition count changed: " + definitions.size());

        NexusWorlds manager = NexusRuntimeProbeAccess.nexus$servers().get(server);
        if (manager == null) throw new IllegalStateException("NexusWorlds manager is not initialized");
        NexusRuntimeProbeAccess access = (NexusRuntimeProbeAccess) (Object) manager;
        if (access.nexus$worlds().containsKey(profile.id()))
            throw new IllegalStateException("fixture world id 12 already exists in isolated test server");

        var compiled = NexusCompiler.compile(server, profile, definitions);
        atlas = NexusCompiler.savedAtlas(compiled.definitions()).orElseThrow();
        world = new NexusWorlds.World(profile, compiled.definitions(),
                NexusWorlds.Endpoint.read(saved.getAsJsonObject("home")));
        world.arrival = saved.has("arrival") && saved.get("arrival").getAsBoolean();
        if (saved.has("arrival_pos") && saved.get("arrival_pos").isJsonPrimitive())
            world.landing = BlockPos.of(saved.get("arrival_pos").getAsLong());
        access.nexus$worlds().put(profile.id(), world);
        level = access.nexus$open(world);
        arrival = NexusArrival.find(level, profile, NexusCompiler.savedTerrain(compiled.definitions()),
                world.landing, world.arrival);
    }

    private void write(String status, String error, BlockPos landing) {
        if (report == null) return;
        try {
            var result = new JsonObject();
            result.addProperty("status", status);
            result.addProperty("profile_id", 12);
            result.addProperty("seed", 22965963841633458L);
            result.addProperty("definition_count", 161);
            result.addProperty("ticks", ticks);
            result.addProperty("future_done", arrival != null && arrival.isDone());
            result.addProperty("error", error);
            if (atlas != null) {
                result.addProperty("atlas_version", atlas.version());
                result.addProperty("atlas_anchor_x", atlas.anchor().anchorX());
                result.addProperty("atlas_anchor_z", atlas.anchor().anchorZ());
                result.addProperty("atlas_anchor_y", atlas.anchor().anchorY());
                result.addProperty("atlas_hill_density_at_anchor", atlas.density(
                        atlas.anchor().anchorX(), atlas.minY() + (int)(atlas.height() * (atlas.fork() ? .84 : .74)),
                        atlas.anchor().anchorZ()));
                result.addProperty("vanilla_stone_full_collision", Blocks.STONE.defaultBlockState()
                        .isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
                result.addProperty("vanilla_sandstone_full_collision", Blocks.SANDSTONE.defaultBlockState()
                        .isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
                result.addProperty("vanilla_stone_collision_bounds", Blocks.STONE.defaultBlockState()
                        .getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO).bounds().toString());
            }
            if ("FAIL".equals(status) && error.contains("No safe generated Nexus surface") && collectedDiagnostics != null)
                result.add("candidate_diagnostics", collectedDiagnostics);
            if (landing != null) {
                result.addProperty("landing_x", landing.getX());
                result.addProperty("landing_y", landing.getY());
                result.addProperty("landing_z", landing.getZ());
            }
            Files.writeString(report, new Gson().toJson(result));
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }

    private java.util.ArrayList<ChunkPos> candidateChunks() {
        int centerX = atlas.anchor().anchorX(), centerZ = atlas.anchor().anchorZ();
        ChunkPos origin = new ChunkPos(centerX >> 4, centerZ >> 4);
        var positions = new java.util.ArrayList<ChunkPos>();
        positions.add(origin);
        for (int radius = 1; positions.size() < NexusArrival.MAX_CHUNKS; radius++)
            for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++)
                if (Math.max(Math.abs(x), Math.abs(z)) == radius && positions.size() < NexusArrival.MAX_CHUNKS)
                    positions.add(new ChunkPos(origin.x() + x, origin.z() + z));
        return positions;
    }

    private void beginCandidateDiagnostics() {
        var futures = new java.util.ArrayList<CompletableFuture<?>>();
        for (ChunkPos position : candidateChunks()) {
            level.getChunkSource().updateChunkForced(position, true);
            futures.add(level.getChunkSource().getChunkFuture(position.x(), position.z(),
                    net.minecraft.world.level.chunk.status.ChunkStatus.FULL, true));
        }
        diagnosticLoads = CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new));
    }

    private com.google.gson.JsonArray candidateDiagnostics() {
        var values = new com.google.gson.JsonArray();
        if (level == null || atlas == null) return values;
        for (ChunkPos chunkPos : candidateChunks()) {
            var value = new JsonObject();
            value.addProperty("chunk_x", chunkPos.x()); value.addProperty("chunk_z", chunkPos.z());
            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkPos.x(), chunkPos.z());
            if (chunk == null) { value.addProperty("loaded", false); values.add(value); continue; }
            value.addProperty("loaded", true);
            int minimum = Integer.MAX_VALUE, maximum = Integer.MIN_VALUE, safe = 0, nonAir = 0;
            var topBlocks = new java.util.TreeMap<String, Integer>();
            var failureReasons = new java.util.TreeMap<String, Integer>();
            var failureBlocks = new java.util.TreeMap<String, Integer>();
            var pos = new BlockPos.MutableBlockPos();
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int height = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                minimum = Math.min(minimum, height); maximum = Math.max(maximum, height);
                if (height <= profile.minY()) continue;
                var topState = chunk.getBlockState(pos.set(chunkPos.getMinBlockX() + x, height - 1,
                        chunkPos.getMinBlockZ() + z));
                if (!topState.isAir()) {
                    nonAir++;
                    topBlocks.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(topState.getBlock()).toString(), 1, Integer::sum);
                }
                int searchTop = Math.min(level.getMaxY() - 3, height + 2);
                for (int y = searchTop; y > level.getMinY(); y--) {
                    pos.set(chunkPos.getMinBlockX() + x, y, chunkPos.getMinBlockZ() + z);
                    var floor = chunk.getBlockState(pos);
                    if (floor.isAir() || floor.is(net.minecraft.tags.BlockTags.LEAVES)) continue;
                    String reason = null;
                    if (!floor.getFluidState().isEmpty()) reason = "fluid";
                    else if (!floor.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
                        reason = "not_full_collision";
                        boolean worldFull = floor.isCollisionShapeFullBlock(level, pos);
                        var shape = floor.getCollisionShape(level, pos);
                        String bounds = shape.isEmpty() ? "empty" : shape.bounds().toString();
                        String id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(floor.getBlock()).toString();
                        failureBlocks.merge(id + "|worldFull=" + worldFull + "|worldBounds=" + bounds, 1, Integer::sum);
                    }
                    else if (net.minecraft.world.entity.EntityTypes.PLAYER.isBlockDangerous(floor)) reason = "dangerous";
                    else if (floor.is(Blocks.MAGMA_BLOCK)) reason = "magma";
                    else if (floor.is(Blocks.POWDER_SNOW)) reason = "powder_snow";
                    else if (floor.is(Blocks.END_PORTAL) || floor.is(Blocks.END_GATEWAY) || floor.is(Blocks.END_PORTAL_FRAME)
                            || floor.is(Content.NEXUS_PORTAL_FRAME)) reason = "portal_block";
                    else if (!chunk.getBlockState(pos.above()).isAir() || !chunk.getBlockState(pos.above(2)).isAir()) reason = "blocked_headroom";
                    if (reason == null) safe++; else failureReasons.merge(reason, 1, Integer::sum);
                    break;
                }
            }
            value.addProperty("height_min", minimum); value.addProperty("height_max", maximum);
            value.addProperty("top_nonair_columns", nonAir); value.addProperty("safe_landing_columns", safe);
            value.add("top_blocks", new Gson().toJsonTree(topBlocks));
            value.add("first_surface_rejections", new Gson().toJsonTree(failureReasons));
            value.add("first_surface_rejection_blocks", new Gson().toJsonTree(failureBlocks));
            values.add(value);
        }
        return values;
    }
}
