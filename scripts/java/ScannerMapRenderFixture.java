package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.zip.CRC32;

/** Real powered scanner fixture; a second tracked frame views the same map 300 blocks away. */
public final class ScannerMapRenderFixture implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.scannerMapWork"));
    private static final BlockPos SCANNER = new BlockPos(2_000_384, 180, 120);
    private static final BlockPos HEART = SCANNER.west();
    private static final BlockPos ROD = HEART.west();
    private static final BlockPos VIEW_FRAME = SCANNER.west(300).above();
    private static final int SCALE = 3;
    private static final int PIXELS_PER_STATE = 20;
    private static final int TARGET_STATES = 30;

    private final Map<BlockPos, BlockState> oldBlocks = new LinkedHashMap<>();
    private final Map<Long, Boolean> oldForced = new LinkedHashMap<>();
    private final Set<ChunkPos> syntheticProfiles = new LinkedHashSet<>();
    private final Map<ChunkPos, Optional<MapSurfaceCache.Persisted>> previousProfiles = new LinkedHashMap<>();
    private final List<String> failures = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer player;
    private ItemFrame sourceFrame, viewFrame;
    private ItemStack mapStack;
    private MapItemSavedData mapData;
    private CartographicScanner.State scannerState;
    private CopperNetworks.Network network;
    private long lastServerTick = -1;
    private long previousCrc;
    private int previousCursor, previousPainted;
    private int stateCount, age;
    private int setupStage;
    private boolean authenticated, setupStarted, profilesReady, clientReady, started, done;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, value) -> {
            if (handler.player.getGameProfile().name().equals("GV2ScannerMap")) player = handler.player;
        });
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, bound) -> {
            if (sender.getScoreboardName().equals("GV2ScannerMap")
                    && message.signedContent().equals("gv2_scanner_map_ready")) authenticated = true;
        });
        ServerLifecycleEvents.SERVER_STARTED.register(value -> {
            server = value;
            level = value.overworld();
            network = CopperNetworks.get(level);
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(value -> {
            if (value == server && !done) finish(new AssertionError("server stopped before map render probe completed"));
        });
    }

    private void tick(MinecraftServer ticking) {
        if (done || ticking != server) return;
        try {
            if (++age > 2400) throw new AssertionError("fixture timeout at stage " + setupStage + " states=" + stateCount);
            if (Files.exists(WORK.resolve("scanner-map-client-failed")))
                throw new AssertionError(Files.readString(WORK.resolve("scanner-map-client-failed")));
            if (!authenticated) return;
            if (!setupStarted) { setup(); return; }
            if (!profilesReady) {
                prepareProfiles();
                return;
            }
            if (!clientReady) {
                if (!Files.exists(WORK.resolve("scanner-map-client-ready"))) return;
                clientReady = true;
                previousCursor = scannerState.cursor;
                previousPainted = colored(mapData);
                previousCrc = crc(mapData.colors);
                lastServerTick = level.getGameTime();
                level.setBlock(ROD, level.getBlockState(ROD).setValue(BlockStateProperties.POWERED, true), 3);
                started = true;
                return;
            }
            if (started && stateCount < TARGET_STATES) recordChangedTick();
            if (stateCount == TARGET_STATES && !Files.exists(WORK.resolve("scanner-map-client-done"))) return;
            if (stateCount == TARGET_STATES) finish(null);
        } catch (Throwable failure) {
            finish(failure);
        }
    }

    private void setup() throws Exception {
        player = server.getPlayerList().getPlayerByName("GV2ScannerMap");
        if (player == null) throw new AssertionError("real scanner map client is missing");
        if (network == null) throw new AssertionError("copper network was not initialized");
        ChunkPos sourceChunk = ChunkPos.containing(SCANNER);
        ChunkPos viewChunk = ChunkPos.containing(VIEW_FRAME);
        // Keep only the scanner's terrain window forced; the player naturally loads the view chunk.
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                ChunkPos chunk = new ChunkPos(sourceChunk.x() + dx, sourceChunk.z() + dz);
                oldForced.putIfAbsent(chunk.pack(), level.getForceLoadedChunks().contains(chunk.pack()));
                level.setChunkForced(chunk.x(), chunk.z(), true);
                level.getChunk(chunk.x(), chunk.z());
            }
        oldForced.putIfAbsent(viewChunk.pack(), level.getForceLoadedChunks().contains(viewChunk.pack()));
        level.getChunk(viewChunk.x(), viewChunk.z());
        BlockPos viewSupport = VIEW_FRAME.below();
        for (BlockPos pos : List.of(SCANNER, HEART, ROD, viewSupport)) {
            BlockState original = level.getBlockState(pos);
            if (!original.isAir()) throw new AssertionError("scanner fixture block is occupied: " + pos);
            oldBlocks.put(pos, original);
        }
        level.setBlock(SCANNER, Content.CARTOGRAPHIC_SCANNER.defaultBlockState(), 3);
        level.setBlock(HEART, Content.MECHANISM_HEART.defaultBlockState(), 3);
        level.setBlock(ROD, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.EAST)
                .setValue(BlockStateProperties.POWERED, false), 3);
        level.setBlock(viewSupport, Blocks.STONE.defaultBlockState(), 3);
        mapStack = MapItem.create(level, SCANNER.getX(), SCANNER.getZ(), (byte) SCALE, true, false);
        mapData = MapItem.getSavedData(mapStack, level);
        if (mapData == null || !CartographicScanner.accepts(level, SCANNER, mapData))
            throw new AssertionError("scale-3 map does not cover scanner position");
        sourceFrame = new ItemFrame(level, SCANNER.above(), Direction.UP);
        sourceFrame.setItem(mapStack.copy());
        if (!level.addFreshEntity(sourceFrame)) throw new AssertionError("failed to add scanner source frame");
        viewFrame = new ItemFrame(level, VIEW_FRAME, Direction.UP);
        viewFrame.setItem(mapStack.copy());
        if (!level.addFreshEntity(viewFrame)) throw new AssertionError("failed to add visible map copy frame");
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().mayfly = true;
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.setNoGravity(true);
        player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        player.teleportTo(level, VIEW_FRAME.getX() + .5, VIEW_FRAME.getY() + .45,
                VIEW_FRAME.getZ() + .5, Set.of(), 0, 90, false);
        scannerState = network.data.scanners.remove(SCANNER.asLong());
        if (scannerState != null) scannerState.close(level);
        scannerState = new CartographicScanner.State();
        network.data.scanners.put(SCANNER.asLong(), scannerState);
        network.data.setDirty();
        previousCursor = scannerState.cursor;
        previousPainted = colored(mapData);
        previousCrc = crc(mapData.colors);
        Files.writeString(WORK.resolve("scanner-map-fixture-ready.json"), new GsonBuilder().create().toJson(Map.of(
                "status", "READY", "map_id", mapStack.get(DataComponents.MAP_ID).id(),
                "source_x", sourceFrame.getX(), "source_y", sourceFrame.getY(), "source_z", sourceFrame.getZ(),
                "view_x", viewFrame.getBlockX(), "view_y", viewFrame.getBlockY(), "view_z", viewFrame.getBlockZ(),
                "scale", SCALE, "source_distance", SCANNER.distManhattan(VIEW_FRAME))));
        setupStarted = true;
        setupStage = 1;
    }

    private void prepareProfiles() throws Exception {
        if (setupStage == 1) {
            // Let the normal cache warm loaded source/view chunks before adding only missing sidecars.
            if (age < 12) return;
            Set<ChunkPos> needed = new LinkedHashSet<>();
            int scale = 1 << mapData.scale;
            int origin = MapScanOrder.origin(SCANNER.getX(), mapData.centerX, scale)
                    | MapScanOrder.origin(SCANNER.getZ(), mapData.centerZ, scale) << 7;
            int valid = 0;
            for (int cursor = 0; cursor < MapScanOrder.LENGTH && valid < TARGET_STATES * PIXELS_PER_STATE; cursor++) {
                int pixel = MapScanOrder.pixel(cursor, origin);
                if (pixel < 0) continue;
                int px = pixel & 127, pz = pixel >> 7;
                int x = mapData.centerX + (px - 64) * scale;
                int z = mapData.centerZ + (pz - 64) * scale;
                needed.add(new ChunkPos(x >> 4, z >> 4));
                int northZ = pz == 0 ? z : z - scale;
                needed.add(new ChunkPos(x >> 4, northZ >> 4));
                valid++;
            }
            if (valid < TARGET_STATES * PIXELS_PER_STATE || needed.size() > 256)
                throw new AssertionError("first scanner pixels exceed bounded profile budget: " + needed.size());
            List<ChunkPos> unloaded = needed.stream()
                    .filter(pos -> level.getChunkSource().getChunkNow(pos.x(), pos.z()) == null).toList();
            List<CompletableFuture<Optional<MapSurfaceCache.Persisted>>> reads = new ArrayList<>(unloaded.size());
            for (ChunkPos pos : unloaded) reads.add(MapSurfaceCache.readStored(level, pos));
            CompletableFuture.allOf(reads.toArray(CompletableFuture[]::new)).whenCompleteAsync((ignored, failure) -> {
                if (failure != null) {
                    fail(new AssertionError("reading scanner profile sidecars failed", failure));
                    return;
                }
                try {
                    List<CompletableFuture<Void>> writes = new ArrayList<>();
                    int relativeHeight = Math.clamp(180 - level.getMinY(), 0, 4095);
                    int packedColumn = 2 | (relativeHeight << 6);
                    int[] columns = new int[MapSurfaceCache.COLUMNS];
                    java.util.Arrays.fill(columns, packedColumn);
                    for (int i = 0; i < unloaded.size(); i++) {
                        ChunkPos pos = unloaded.get(i);
                        Optional<MapSurfaceCache.Persisted> old = reads.get(i).join();
                        previousProfiles.put(pos, old);
                        if (old.isPresent() && old.get().version() == MapSurfaceCache.VERSION
                                && old.get().complete() && old.get().columns().length == MapSurfaceCache.COLUMNS) continue;
                        syntheticProfiles.add(pos);
                        writes.add(MapSurfaceCache.writeStored(level, pos,
                                new MapSurfaceCache.Persisted(MapSurfaceCache.VERSION, true, columns.clone())));
                    }
                    CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new)).whenCompleteAsync((ignoredWrites, writeFailure) -> {
                        if (writeFailure != null) fail(new AssertionError("writing bounded scanner profiles failed", writeFailure));
                        else setupStage = 2;
                    }, server);
                } catch (Throwable error) { fail(error); }
            }, server);
            setupStage = 10;
            return;
        }
        if (setupStage != 2) return;
        int scale = 1 << mapData.scale;
        int origin = MapScanOrder.origin(SCANNER.getX(), mapData.centerX, scale)
                | MapScanOrder.origin(SCANNER.getZ(), mapData.centerZ, scale) << 7;
        MapRaster.Sample current = new MapRaster.Sample(), north = new MapRaster.Sample();
        int valid = 0;
        for (int cursor = 0; cursor < MapScanOrder.LENGTH && valid < TARGET_STATES * PIXELS_PER_STATE; cursor++) {
            int pixel = MapScanOrder.pixel(cursor, origin);
            if (pixel < 0) continue;
            int px = pixel & 127, pz = pixel >> 7;
            int x = mapData.centerX + (px - 64) * scale;
            int z = mapData.centerZ + (pz - 64) * scale;
            MapRaster.CacheResult a = MapSurfaceCache.sample(level, x, z, scale, current);
            MapRaster.CacheResult b = MapSurfaceCache.sample(level, x, pz == 0 ? z : z - scale, scale, north);
            if (a != MapRaster.CacheResult.READY || b != MapRaster.CacheResult.READY) return;
            valid++;
        }
        if (valid != TARGET_STATES * PIXELS_PER_STATE) return;
        profilesReady = true;
        Files.writeString(WORK.resolve("scanner-map-profiles-ready"), Integer.toString(neededProfileCount()));
    }

    private int neededProfileCount() { return previousProfiles.size(); }

    private void recordChangedTick() throws Exception {
        CopperNetworks.Component component = network.members.get(SCANNER.asLong());
        CartographicScanner.State state = network.data.scanners.get(SCANNER.asLong());
        if (component == null || component.dirty || component.hearts != 1 || component.voltage <= 0) {
            if (stateCount == 0) return;
            throw new AssertionError("actual powered copper scanner component disappeared");
        }
        if (state == null || state.frame != sourceFrame) throw new AssertionError("CopperNetworks is not working the source frame");
        int painted = colored(mapData);
        long crc = crc(mapData.colors);
        long now = level.getGameTime();
        if (state.cursor == previousCursor && painted == previousPainted) {
            if (stateCount == 0) return;
            throw new AssertionError("powered scanner skipped a changed server tick after sequence started");
        }
        if (stateCount == 0) lastServerTick = now - 1;
        if (now != lastServerTick + 1)
            throw new AssertionError("scanner changed-state ticks are not consecutive: " + lastServerTick + " -> " + now);
        int cursorDelta = state.cursor - previousCursor;
        int paintedDelta = painted - previousPainted;
        if (cursorDelta != PIXELS_PER_STATE || paintedDelta != PIXELS_PER_STATE || crc == previousCrc)
            throw new AssertionError("expected 20 newly drawn map pixels this actual server tick; cursor="
                    + cursorDelta + " painted=" + paintedDelta + " priorTick=" + lastServerTick);
        stateCount++;
        JsonObject row = new JsonObject();
        row.addProperty("sequence", stateCount);
        row.addProperty("server_tick", now);
        row.addProperty("cursor", state.cursor);
        row.addProperty("painted", painted);
        row.addProperty("crc32", crc);
        Files.writeString(WORK.resolve("scanner-map-states.jsonl"), row + "\n",
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        previousCursor = state.cursor;
        previousPainted = painted;
        previousCrc = crc;
        lastServerTick = now;
        if (stateCount == TARGET_STATES) {
            level.setBlock(ROD, level.getBlockState(ROD).setValue(BlockStateProperties.POWERED, false), 3);
            JsonObject complete = new JsonObject();
            complete.addProperty("status", "READY_FOR_CLIENT_ACK");
            complete.addProperty("states", stateCount);
            complete.addProperty("profile_chunks", previousProfiles.size());
            Files.writeString(WORK.resolve("scanner-map-server-done.json"), complete.toString());
        }
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        try {
            cleanup();
            JsonObject report = new JsonObject();
            report.addProperty("status", failure == null ? "PASS" : "FAIL");
            report.addProperty("states", stateCount);
            report.addProperty("profiles_touched", previousProfiles.size());
            report.addProperty("synthetic_profiles", syntheticProfiles.size());
            report.add("failures", new GsonBuilder().create().toJsonTree(failures));
            report.addProperty("error", failure == null ? "" : failure.toString());
            Files.writeString(WORK.resolve("scanner-map-server-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
            if (failure != null) failure.printStackTrace();
            server.halt(false);
        } catch (Throwable cleanupFailure) {
            if (failure != null) cleanupFailure.addSuppressed(failure);
            cleanupFailure.printStackTrace();
            server.halt(false);
        }
    }

    private void fail(Throwable failure) {
        failures.add(failure.toString());
        finish(failure);
    }

    private void cleanup() {
        if (level != null) {
            level.setBlock(ROD, oldBlocks.getOrDefault(ROD, Blocks.AIR.defaultBlockState()), 3);
            for (var entry : oldBlocks.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (network != null && scannerState != null) {
                scannerState.close(level);
                network.data.scanners.remove(SCANNER.asLong());
                network.data.setDirty();
            }
            if (sourceFrame != null && !sourceFrame.isRemoved()) sourceFrame.discard();
            if (viewFrame != null && !viewFrame.isRemoved()) viewFrame.discard();
            if (player != null && !player.isRemoved()) {
                player.getInventory().clearContent();
                player.setNoGravity(false);
            }
            if (!syntheticProfiles.isEmpty()) {
                List<CompletableFuture<Void>> restores = new ArrayList<>(syntheticProfiles.size());
                for (ChunkPos pos : syntheticProfiles) {
                    MapSurfaceCache.Persisted prior = previousProfiles.getOrDefault(pos, Optional.empty()).orElse(
                            new MapSurfaceCache.Persisted(MapSurfaceCache.VERSION, false, new int[0]));
                    restores.add(MapSurfaceCache.writeStored(level, pos, prior));
                }
                CompletableFuture<Void> all = CompletableFuture.allOf(restores.toArray(CompletableFuture[]::new));
                server.managedBlock(all::isDone);
                all.join();
            }
            for (var entry : oldForced.entrySet()) {
                ChunkPos pos = ChunkPos.unpack(entry.getKey());
                level.setChunkForced(pos.x(), pos.z(), entry.getValue());
            }
        }
    }

    private static int colored(MapItemSavedData data) {
        int count = 0;
        for (byte value : data.colors) if ((value & 255) / 4 != 0) count++;
        return count;
    }

    private static long crc(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        return crc.getValue();
    }
}
