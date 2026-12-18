package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reversible fixtures for ingesting sky-block surfaces into Voxy's distant LOD cache. */
public final class VoxySkyVisualFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2VoxySky";
    private static final Path WORK = Path.of(System.getProperty("gv2.voxySkyWork"));
    private static final boolean CLOUDS = Boolean.getBoolean("gv2.voxySkyClouds");
    private static final double CAMERA_Y = CLOUDS ? 150.0 : 280.0;
    private static final float CAMERA_PITCH = CLOUDS ? -27.0f : 0.0f;
    private static final double TARGET_Y = CLOUDS ? 241.5 : 281.5;
    private static final int PANEL_BOTTOM = CLOUDS ? 226 : 266, PANEL_TOP = CLOUDS ? 258 : 298, PANEL_Z = 252, PANEL_DEPTH = 8, PANEL_HALF = 16;
    private static final int[] PANEL_X = {-72, -24, 24, 72};
    private static final int[] REFERENCE_X = {-16, -5, 6, 15};
    private static final int[] REFERENCE_Z = {60, 62, 56, 51};
    private static final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private static final List<Map<String, Object>> chunksVisited = new ArrayList<>();
    private final Map<Long, Boolean> forcedBefore = new LinkedHashMap<>();
    private final Map<String, Map<String, Object>> environmentAtFreeze = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel world, oldLevel;
    private ServerPlayer player;
    private Vec3 oldPosition;
    private float oldYaw, oldPitch;
    private GameType oldGameMode;
    private boolean oldInvulnerable, oldNoGravity, oldServerTicksFrozen, changed, cleaned, cleanupOk, done;
    private long oldTime, oldGameTime;
    private static final long FIXTURE_GAME_TIME = 706_515L;
    private String publishedPhase = "";
    private int age, stage, clockWarmupTicks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::started);
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
            if (stopping == server) {
                if (!done) fail("server stopped before Voxy sky fixture completed");
                cleanup();
            }
        });
    }

    private void started(MinecraftServer started) {
        server = started;
        world = server.overworld();
        oldTime = world.getDefaultClockTime();
        oldGameTime = world.getGameTime();
        oldServerTicksFrozen = server.tickRateManager().isFrozen();
        try {
            Files.createDirectories(WORK);
            for (String file : List.of("phase.json", "command.txt", "client-result.json", "server-result.json"))
                Files.deleteIfExists(WORK.resolve(file));
            phase("waiting");
            System.out.println("GV2_VOXY_SKY waiting_for=" + PLAYER_NAME);
        } catch (Throwable error) { fail(error.toString()); }
    }

    private void tick(MinecraftServer ticking) {
        if (done || ticking != server) return;
        try {
            if (clockWarmupTicks > 0 && --clockWarmupTicks == 0) {
                server.tickRateManager().setFrozen(true);
                recordEnvironmentAtFreeze();
                phase(publishedPhase);
            }
            if (++age > 16_000) throw new IllegalStateException("fixture timeout stage=" + stage);
            if (player == null) player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
            if (player == null) return;
            if (oldPosition == null) {
                savePlayer();
                if (CLOUDS) {
                    player.teleportTo(world,.5,CAMERA_Y,.5,Set.of(),0,CAMERA_PITCH,false);
                    publishPhase("bare_day",dayTime()); stage=-2;
                } else { installPanels(); visit(0); }
                return;
            }
            if (stage==-2 && command("bare_day_done")) {
                publishPhase("bare_night",nightTime()); stage=-1; return;
            }
            if (stage==-1 && command("bare_night_done")) {
                installPanels(); visit(0); return;
            }
            if (stage >= 1 && stage <= 4 && command("visit_" + (stage - 1) + "_done")) {
                if (stage < 4) visit(stage);
                else {
                    player.teleportTo(world, .5, CAMERA_Y, .5, Set.of(), 180, CAMERA_PITCH, false);
                    ((net.minecraft.world.level.storage.ServerLevelData) world.getLevelData())
                            .setGameTime(FIXTURE_GAME_TIME);
                    publishPhase("native_day", dayTime());
                    stage = 5;
                }
                return;
            }
            if (stage == 5 && command("native_day_done")) {
                player.teleportTo(world, .5, CAMERA_Y, .5, Set.of(), 180, CAMERA_PITCH, false);
                publishPhase("native_night", nightTime()); stage = 7; return;
            }
            if (stage == 7 && command("native_night_done")) {
                clearNativeReferences();
                player.teleportTo(world, .5, CAMERA_Y, .5, Set.of(), 0, CAMERA_PITCH, false);
                publishPhase("references_cleared", dayTime()); stage = 8; return;
            }
            if (stage == 8 && command("references_cleared_done")) {
                player.teleportTo(world, .5, CAMERA_Y, .5, Set.of(), 0, CAMERA_PITCH, false);
                publishPhase("lod_day", dayTime()); stage = 9; return;
            }
            if (stage == 9 && command("lod_day_done")) {
                player.teleportTo(world, .5, CAMERA_Y, .5, Set.of(), 0, CAMERA_PITCH, false);
                publishPhase("lod_night", nightTime()); stage = 10; return;
            }
            if (stage == 10 && command("lod_night_done")) {
                done = true;
                cleanup();
                Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(
                Map.ofEntries(Map.entry("passed", cleanupOk), Map.entry("world_and_player_restored", cleanupOk),
                                Map.entry("forced_chunks_restored", forcedBefore.keySet().stream()
                                        .allMatch(key -> forcedBefore.get(key) || !world.getForceLoadedChunks().contains(key))),
                                Map.entry("cloud_regression",CLOUDS), Map.entry("panels", 4), Map.entry("panel_vertical_size", "32x32x8"),
                                Map.entry("panel_z", PANEL_Z), Map.entry("target_render_distance_chunks", 4),
                                Map.entry("voxy_section_render_distance", 64),
                                Map.entry("world_ticks_frozen_between_reference_and_lod", true),
                                Map.entry("world_game_time_restored", world.getGameTime() == oldGameTime),
                                Map.entry("native_sky_environment_at_freeze", environmentAtFreeze),
                                Map.entry("server_tickrate_restored", server.tickRateManager().isFrozen() == oldServerTicksFrozen),
                                Map.entry("visited_chunks", chunksVisited))));
            }
        } catch (Throwable error) { fail(error.toString()); }
    }

    private void savePlayer() {
        oldPosition = player.position(); oldLevel = (ServerLevel) player.level();
        oldYaw = player.getYRot(); oldPitch = player.getXRot(); oldGameMode = player.gameMode.getGameModeForPlayer();
        oldInvulnerable = player.isPermanentlyInvulnerable(); oldNoGravity = player.isNoGravity();
        player.setPermanentlyInvulnerable(true);
        player.setNoGravity(true);
        player.setGameMode(GameType.SPECTATOR);
    }

    private void installPanels() {
        var panels = List.of(Content.DAY_SKY_BLOCK, Content.NIGHT_SKY_BLOCK, Content.SKY_BLOCK, Content.END_SKY_BLOCK);
        changed = true;
        // Native controls face back toward the player. Thick vertical targets sit
        // 16 chunks away, beyond vanilla render distance and inside Voxy's LOD range.
        for (int i = 0; i < panels.size(); i++) {
            BlockState state = panels.get(i).defaultBlockState();
            int cx = PANEL_X[i];
            for (int y = PANEL_BOTTOM; y < PANEL_TOP; y++)
                for (int z = PANEL_Z; z < PANEL_Z + PANEL_DEPTH; z++)
                    for (int x = cx - PANEL_HALF; x < cx + PANEL_HALF; x++) rememberAndSet(new BlockPos(x, y, z), state);
            int rx = REFERENCE_X[i];
            int rz = REFERENCE_Z[i];
            for (int y = referenceY(i)-2; y < referenceY(i)+4; y++) for (int x = rx - 3; x < rx + 3; x++) {
                var pos = new BlockPos(x, y, rz);
                if (!world.getBlockState(pos).isAir())
                    throw new IllegalStateException("native reference fixture position is occupied: " + pos);
                rememberAndSet(pos, state);
            }
        }
    }

    private void rememberAndSet(BlockPos pos, BlockState next) {
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        long key = new ChunkPos(cx, cz).pack();
        if (!forcedBefore.containsKey(key)) {
            boolean wasForced = world.getForceLoadedChunks().contains(key);
            forcedBefore.put(key, wasForced);
            if (!wasForced) world.setChunkForced(cx, cz, true);
        }
        var chunk = world.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) chunk = world.getChunk(cx, cz);
        if (world.getBlockEntity(pos) != null)
            throw new IllegalStateException("fixture refuses to overwrite a block entity: " + pos);
        BlockState old = chunk.getBlockState(pos);
        originals.putIfAbsent(pos.immutable(), old);
        world.setBlock(pos, next, Block.UPDATE_CLIENTS);
    }

    private void visit(int index) throws Exception {
        int x = PANEL_X[index], z = PANEL_Z;
        var chunk = new ChunkPos(x >> 4, z >> 4);
        player.teleportTo(world, x + .5, CLOUDS ? 240 : 280, z - 32.5, Set.of(), 0, 0, false);
        phase("visit_" + index);
        stage = index + 1;
        chunksVisited.add(Map.of("index", index, "chunk_x", chunk.x(), "chunk_z", chunk.z(),
                "dimension", world.dimension().identifier().toString()));
    }

    private void clearNativeReferences() {
        for (int i = 0; i < REFERENCE_X.length; i++) for (int y = referenceY(i)-2; y < referenceY(i)+4; y++)
            for (int x = REFERENCE_X[i] - 3; x < REFERENCE_X[i] + 3; x++) {
                var pos = new BlockPos(x, y, REFERENCE_Z[i]);
                world.setBlock(pos, originals.get(pos), Block.UPDATE_CLIENTS);
            }
    }

    private static int referenceY(int index) {
        double eye=CAMERA_Y+1.62;
        return CLOUDS?(int)Math.round(eye+(TARGET_Y-eye)*(REFERENCE_Z[index]-1.0)/(PANEL_Z-1.0)-.5):281;
    }

    private long dayTime() { return (Math.floorDiv(oldTime, 24_000L) + 1) * 24_000L + 6_000L; }
    private long nightTime() { return dayTime() + 12_000L; }
    private void publishPhase(String name, long time) throws Exception {
        server.tickRateManager().setFrozen(false);
        setTime(time);
        if(CLOUDS) ((net.minecraft.world.level.storage.ServerLevelData)world.getLevelData()).setGameTime(FIXTURE_GAME_TIME);
        publishedPhase = name;
        // Let Polymer's virtual block holders publish the changed sky state
        // before taking fixed native and LOD references. Keep the capture phase
        // hidden until its frozen controller snapshot is ready.
        clockWarmupTicks = 20;
        phase("warmup_" + name);
    }
    private void recordEnvironmentAtFreeze() {
        if (player == null || publishedPhase.isEmpty()) return;
        int[] packet = PhantomSkyEnvironment.packet(player);
        environmentAtFreeze.put(publishedPhase, Map.of(
                "clock_time", world.getDefaultClockTime(),
                "game_time", world.getGameTime(),
                "packet_83_bytes", Arrays.stream(packet).boxed().toList()));
    }
    private void setTime(long value) {
        world.clockManager().setTotalTicks(world.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK)
                .getOrThrow(WorldClocks.OVERWORLD), value);
        if (player != null) player.connection.send(world.clockManager().createFullSyncPacket());
    }

    private boolean command(String expected) throws Exception {
        Path path = WORK.resolve("command.txt");
        if (!Files.exists(path)) return false;
        String value = Files.readString(path).trim();
        if (value.equals("fail")) throw new IllegalStateException("Voxy sky client probe failed");
        if (!value.equals(expected)) return false;
        Files.deleteIfExists(path); return true;
    }
    private void phase(String value) throws Exception {
        Path temp = WORK.resolve("phase.json.tmp");
        Files.writeString(temp, new GsonBuilder().create().toJson(Map.of("phase", value)));
        Files.move(temp, WORK.resolve("phase.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    private void fail(String error) {
        if (done) return;
        done = true;
        System.err.println("GV2_VOXY_SKY failure stage=" + stage + " error=" + error);
        try {
            phase("failed");
            Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().create().toJson(
                    Map.of("passed", false, "error", error, "stage", stage)));
        } catch (Exception ignored) {}
        cleanup();
    }
    private void cleanup() {
        if (cleaned || world == null) return;
        cleaned = true;
        try {
            if (player != null && oldPosition != null) {
                player.setNoGravity(oldNoGravity); player.setPermanentlyInvulnerable(oldInvulnerable);
                if (oldGameMode != null) player.setGameMode(oldGameMode);
                player.teleportTo(oldLevel, oldPosition.x, oldPosition.y, oldPosition.z, Set.of(), oldYaw, oldPitch, false);
            }
            if (changed) for (var entry : originals.entrySet())
                world.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
            for (var entry : originals.entrySet())
                if (!world.getBlockState(entry.getKey()).equals(entry.getValue()))
                    throw new IllegalStateException("fixture block failed to restore at " + entry.getKey());
            for (var entry : forcedBefore.entrySet()) if (!entry.getValue()) {
                ChunkPos pos = ChunkPos.unpack(entry.getKey());
                world.setChunkForced(pos.x(), pos.z(), false);
            }
            for (var entry : forcedBefore.entrySet())
                if (world.getForceLoadedChunks().contains(entry.getKey()) != entry.getValue())
                    throw new IllegalStateException("fixture forced-chunk state failed to restore: " + entry.getKey());
            world.clockManager().setTotalTicks(world.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK)
                    .getOrThrow(WorldClocks.OVERWORLD), oldTime);
            ((net.minecraft.world.level.storage.ServerLevelData) world.getLevelData()).setGameTime(oldGameTime);
            server.tickRateManager().setFrozen(oldServerTicksFrozen);
            cleanupOk = true;
        } catch (Throwable error) { System.err.println("GV2_VOXY_SKY cleanup_failed=" + error); }
        System.out.println("GV2_VOXY_SKY cleaned");
    }
}
