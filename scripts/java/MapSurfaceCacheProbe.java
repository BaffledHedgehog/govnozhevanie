package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import dev.govnoshevanie2.coppershockprobe.mixin.MapSurfaceBackfillProgressAccessor;
import dev.govnoshevanie2.coppershockprobe.mixin.MapSurfaceBackfillTypeAccessor;
import dev.govnoshevanie2.coppershockprobe.mixin.MapSurfaceChunkMapAccessor;
import dev.govnoshevanie2.coppershockprobe.mixin.MapSurfaceTrackedEntityAccessor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Opt-in native check for exact cached scales, dirty-column refresh, and sidecar persistence. */
public final class MapSurfaceCacheProbe implements ModInitializer {
    private static final int SCANNER_FRONTIER_SEED = 400;
    private static final Path RESULT = Path.of(System.getProperty("gv2.mapSurfaceCacheOutput",
            ".tools/map-surface-check/result.json"));

    @Override public void onInitialize() {
        if (System.getProperty("gv2.mapSurfaceCacheOutput") == null) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    /** Captures packets while retaining normal entity tracking eligibility. */
    private static final class TrackingPackets extends ServerGamePacketListenerImpl {
        final List<Packet<?>> sent = new ArrayList<>();

        TrackingPackets(ServerPlayer actor) {
            super(actor.level().getServer(), new Connection(PacketFlow.SERVERBOUND), actor,
                    CommonListenerCookie.createInitial(actor.getGameProfile(), false));
            actor.connection = this;
        }

        @Override public void send(Packet<?> packet) { sent.add(packet); }
        @Override public void send(Packet<?> packet, io.netty.channel.ChannelFutureListener listener) { sent.add(packet); }
        @Override public boolean isAcceptingMessages() { return true; }
    }

    private static final class Session {
        final MinecraftServer server;
        final ServerLevel level;
        final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> original = new LinkedHashMap<>();
        int ticks, phase;
        LevelChunkRef chunk;
        BlockPos changedPos;
        int poolY;
        final List<ChunkPos> syntheticChunks = new ArrayList<>();
        final LinkedHashSet<ChunkPos> scannerProfiles = new LinkedHashSet<>();
        final LinkedHashSet<ChunkPos> testForceLeases = new LinkedHashSet<>();
        final Set<ChunkPos> firstFrontierUnloaded = new HashSet<>();
        final List<MapRaster.Sample> realExpected = new ArrayList<>();
        final Path roundTripFixture = RESULT.resolveSibling("roundtrip-fixture.json");
        long benchmarkNanos;
        int warmupTicks, measuredTicks, rateCursorBase, rateColorBase, gatedTicks, packetCadenceTicks;
        int phase12Ticks, phase12StoredReads;
        BlockPos rateScanner;
        ItemFrame packetFrame, packetFrameStacked;
        ServerPlayer packetProbePlayer;
        TrackingPackets packetSink;
        boolean packetExpected, packetViewerTracked;
        boolean cornerTraversalStarted;
        int cornerTraversalTicks;
        int terrainTicks, terrainMaxHeld, terrainMaxPixels;
        long gatedChunkKey = Long.MIN_VALUE;
        int cursorAtGate;
        boolean scannerGateReleased;
        ItemFrame rateFrame;
        MapItemSavedData rateMap;
        CartographicScanner.State rateState;
        boolean syntheticWritesReady, syntheticCleanupComplete;
        boolean fixtureChanged, done, readPending, sidecarRoundTrip;
        boolean backfillSawMissing;
        boolean backfillGateReadStarted, backfillGateReadComplete;
        boolean phase12InvalidationComplete;
        String phase12InitFailure;
        String phase12LastResults = "not-started", phase12StoredSummary = "not-read";
        JsonObject preRestartProbe = new JsonObject();
        MapSurfaceBackfillProgressAccessor backfillProgress;
        boolean backfillReleased;

        Session(MinecraftServer server) { this.server = server; level = server.overworld(); }

        void start() {
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) fail("server stopped before probe completion");
                finish();
            });
            if (Files.exists(roundTripFixture)) {
                try {
                    JsonObject fixture = JsonParser.parseString(Files.readString(roundTripFixture)).getAsJsonObject();
                    String status = fixture.get("status").getAsString();
                    if ("PREPARED_BACKFILL".equals(status)) {
                        if (fixture.has("pre_restart_probe") && fixture.get("pre_restart_probe").isJsonObject()) {
                            preRestartProbe = fixture.getAsJsonObject("pre_restart_probe").deepCopy();
                            JsonArray priorChecks = preRestartProbe.getAsJsonArray("checks");
                            if (priorChecks != null) for (var entry : priorChecks)
                                checks.add(entry.getAsString());
                        }
                        JsonArray expected = fixture.getAsJsonArray("real_unloaded_expected");
                        for (var entry : expected) {
                            JsonObject sample = entry.getAsJsonObject();
                            MapRaster.Sample value = new MapRaster.Sample();
                            value.color = net.minecraft.world.level.material.MapColor.byId(sample.get("color").getAsInt());
                            value.height = sample.get("height").getAsDouble();
                            value.water = sample.get("water").getAsDouble();
                            realExpected.add(value);
                        }
                        configureBackfillTarget(fixture);
                        phase = 12;
                        System.out.println("GV2_MAP_SURFACE_CACHE_PROBE validating raw-NBT backfill after restart");
                    }
                } catch (Exception error) { fail("round-trip fixture could not be read: " + error.getClass().getSimpleName()); }
            }
            System.out.println("GV2_MAP_SURFACE_CACHE_PROBE waiting for a loaded spawn chunk");
        }

        void tick(MinecraftServer ticking) {
            if (done || ticking != server) return;
            try {
                if (++ticks > 1200) { fail("probe timed out at phase " + phase); finish(); return; }
                if (packetExpected) verifyMapPacketFromPreviousTick();
                if (phase == 0) {
                    ChunkPos fixturePos = new ChunkPos(0, 0);
                    boolean forceZeroWasPresent = level.getForceLoadedChunks().contains(fixturePos.pack());
                    var loaded = level.getChunkSource().getChunkNow(0, 0);
                    if (loaded == null) loaded = level.getChunk(0, 0);
                    if (!forceZeroWasPresent) {
                        level.setChunkForced(0, 0, true);
                        testForceLeases.add(fixturePos);
                    }
                    boolean firstFixtureTick = chunk == null;
                    chunk = new LevelChunkRef(loaded, loaded.getPos());
                    // This disposable fixture can survive an interrupted prior check.
                    // Refresh its owned chunk before comparing live terrain with cached colors.
                    if (firstFixtureTick) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                        MapSurfaceCache.changed(loaded, new BlockPos(x, level.getMinY(), z));
                    if (compareAllScales(false)) { checks.add("all_scales_match_native_sample"); phase = 1; }
                } else if (phase == 1) {
                    prepareWaterFixture();
                    fixtureChanged = true; phase = 2;
                } else if (phase == 2) {
                    if (compareAllScales(true)) {
                        checks.add("all_scales_match_water_depth_and_slope");
                        changedPos = new BlockPos(chunk.pos.getMinBlockX() + 8, poolY + 1,
                                chunk.pos.getMinBlockZ() + 8);
                        setFixture(changedPos, Blocks.WOOL.red().defaultBlockState());
                        phase = 3;
                    }
                } else if (phase == 3) {
                    if (compareAllScales(false)) { checks.add("changed_upper_block_refreshed_all_scales"); phase = 4; }
                } else if (phase == 4) {
                    if (!readPending) {
                        readPending = true;
                        MapSurfaceCache.readStored(level, chunk.pos).whenCompleteAsync((stored, failure) -> {
                            readPending = false;
                            if (failure != null) { fail("sidecar read failed: " + failure.getClass().getSimpleName()); return; }
                            var value = stored == null ? null : stored.orElse(null);
                            if (value != null && value.version() == MapSurfaceCache.VERSION && value.complete()
                                    && value.columns().length == MapSurfaceCache.COLUMNS && storedColumnMatches(value)) {
                                checks.add("changed_profile_roundtripped_through_native_sidecar");
                                phase = 5;
                            }
                        }, server);
                    }
                } else if (phase == 5) {
                    assertFixtureChunkIdentity("before fixture restore");
                    restoreFixture();
                    fixtureChanged = false;
                    phase = 6;
                } else if (phase == 6) {
                    if (compareAllScales(false) && !readPending) {
                        readPending = true;
                        MapSurfaceCache.readStored(level, chunk.pos).whenCompleteAsync((stored, failure) -> {
                            readPending = false;
                            if (failure != null) { fail("restored sidecar read failed: " + failure.getClass().getSimpleName()); return; }
                            var value = stored == null ? null : stored.orElse(null);
                            if (value != null && value.version() == MapSurfaceCache.VERSION && value.complete()
                                    && value.columns().length == MapSurfaceCache.COLUMNS && storedColumnMatches(value)) {
                                sidecarRoundTrip = true;
                                checks.add("restored_profile_persisted_after_fixture_cleanup");
                                checks.add("configured_scan_budget_20_pixels_per_tick");
                                prepareScannerFrontierProfiles();
                            }
                        }, server);
                    }
                } else if (phase == 7) {
                    if (syntheticWritesReady) {
                        int scale = 1 << rateMap.scale;
                        int origin = MapScanOrder.origin(rateScanner.getX(), rateMap.centerX, scale)
                                | MapScanOrder.origin(rateScanner.getZ(), rateMap.centerZ, scale) << 7;
                        MapSurfaceStorageReadGate.hold(gatedChunkKey);
                        MapSurfaceCache.prefetch(level, rateMap, origin, 0);
                        rateCursorBase = rateState.cursor;
                        cursorAtGate = rateState.cursor;
                        rateColorBase = colored(rateMap);
                        phase = 8;
                    }
                } else if (phase == 8) {
                    runScannerRateTick();
                } else if (phase == 9 && syntheticWritesReady) {
                    runCornerTraversalProbe();
                } else if (phase == 10) {
                    runTerrainPipelineProbe();
                } else if (phase == 13 && ++terrainTicks >= 4) {
                    finish();
                } else if (phase == 11) {
                    prepareRawBackfillFixture();
                } else if (phase == 12) {
                    validateRealUnloadedRoundTrip();
                }
            } catch (Throwable error) {
                fail(error.getClass().getSimpleName() + ": " + error.getMessage()); finish();
            }
        }

        private boolean compareAllScales(boolean expectWater) {
            assertFixtureChunkIdentity("during all-scale comparison");
            int loadedBefore = level.getChunkSource().getLoadedChunksCount();
            int forcedBefore = level.getForceLoadedChunks().size();
            for (int mapScale = 0; mapScale <= 4; mapScale++) {
                int scale = 1 << mapScale;
                int local = scale == 16 ? 0 : 8;
                int x = chunk.pos.getMinBlockX() + local;
                int z = chunk.pos.getMinBlockZ() + local;
                int northZ = scale == 16 ? z : z - scale;
                MapRaster.Sample expected = new MapRaster.Sample(), northExpected = new MapRaster.Sample();
                MapRaster.Sample cached = new MapRaster.Sample(), northCached = new MapRaster.Sample();
                MapRaster.sample(level, chunk.chunk, x, z, scale, expected);
                MapRaster.CacheResult status = MapRaster.sampleCached(level, x, z, scale, cached);
                if (status != MapRaster.CacheResult.READY) return false;
                MapRaster.sample(level, chunk.chunk, x, northZ, scale, northExpected);
                if (MapRaster.sampleCached(level, x, northZ, scale, northCached) != MapRaster.CacheResult.READY) return false;
                if (expected.color != cached.color || Double.compare(expected.height, cached.height) != 0
                        || Double.compare(expected.water, cached.water) != 0) {
                    int raw = MapSurfaceCache.column(level, x, z);
                    throw new AssertionError("scale " + mapScale + " sample mismatch at (" + x + "," + z + ")"
                            + " expected=" + describe(expected) + " cachedMip=" + describe(cached)
                            + " rawBase=" + describePacked(raw) + " northExpected=" + describe(northExpected)
                            + " northCached=" + describe(northCached));
                }
                MapItemSavedData map = MapItemSavedData.createFresh(x, z, (byte) mapScale,
                        false, false, level.dimension());
                if (MapRaster.packed(map, 64, 64, expected, northExpected)
                        != MapRaster.packed(map, 64, 64, cached, northCached)) {
                    throw new AssertionError("scale " + mapScale + " packed shade mismatch");
                }
                if (expectWater && mapScale == 0 && (expected.water < 1
                        || Double.compare(expected.height, northExpected.height) == 0))
                    throw new AssertionError("water depth or slope fixture was not visible at scale 0");
            }
            if (loadedBefore != level.getChunkSource().getLoadedChunksCount()
                    || forcedBefore != level.getForceLoadedChunks().size()) {
                throw new AssertionError("cache sample changed loaded or force-loaded chunk counts");
            }
            return true;
        }

        private String describePacked(int packed) {
            if (packed < 0) return "status=" + packed;
            return "{colorId=" + MapSurfaceCache.colorId(packed)
                    + ",height=" + MapSurfaceCache.height(level, packed)
                    + ",water=" + MapSurfaceCache.waterDepth(packed) + "}";
        }

        private static String describe(MapRaster.Sample sample) {
            return "{colorId=" + (sample.color == null ? "null" : sample.color.id)
                    + ",height=" + sample.height + ",water=" + sample.water + "}";
        }

        private void restoreFixture() {
            if (!fixtureChanged) return;
            for (var entry : original.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 2);
            original.clear();
        }

        private void assertFixtureChunkIdentity(String when) {
            if (chunk == null) return;
            var current = level.getChunkSource().getChunkNow(chunk.pos.x(), chunk.pos.z());
            if (current != chunk.chunk)
                throw new AssertionError("fixture LevelChunk identity changed " + when + " at " + chunk.pos
                        + ": held=" + Integer.toHexString(System.identityHashCode(chunk.chunk))
                        + " current=" + (current == null ? "unloaded" : Integer.toHexString(System.identityHashCode(current))));
        }

        private void releaseTestForceLeases() {
            for (ChunkPos pos : testForceLeases) level.setChunkForced(pos.x(), pos.z(), false);
            testForceLeases.clear();
        }

        private void prepareWaterFixture() {
            poolY = chunk.chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8);
            if (poolY + 3 >= level.getMaxY() || poolY - 1 < level.getMinY())
                throw new AssertionError("no room for water fixture");
            int minX = chunk.pos.getMinBlockX(), minZ = chunk.pos.getMinBlockZ();
            for (int z = 6; z <= 9; z++) for (int x = 6; x <= 9; x++)
                setFixture(new BlockPos(minX + x, poolY - 1, minZ + z), Blocks.STONE.defaultBlockState());
            for (int y = poolY; y <= poolY + 1; y++) {
                for (int p = 6; p <= 9; p++) {
                    setFixture(new BlockPos(minX + 5, y, minZ + p), Blocks.STONE.defaultBlockState());
                    setFixture(new BlockPos(minX + 10, y, minZ + p), Blocks.STONE.defaultBlockState());
                    setFixture(new BlockPos(minX + p, y, minZ + 5), Blocks.STONE.defaultBlockState());
                    setFixture(new BlockPos(minX + p, y, minZ + 10), Blocks.STONE.defaultBlockState());
                }
            }
            for (int y = poolY; y <= poolY + 1; y++) for (int z = 6; z <= 9; z++) for (int x = 6; x <= 9; x++)
                setFixture(new BlockPos(minX + x, y, minZ + z), Blocks.WATER.defaultBlockState());
            // A raised, contrasting cell creates a deterministic height slope beside the pool.
            setFixture(new BlockPos(minX + 8, poolY + 2, minZ + 7), Blocks.WOOL.red().defaultBlockState());
        }

        private void setFixture(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
            original.putIfAbsent(pos, level.getBlockState(pos));
            level.setBlock(pos, state, 2);
        }

        private boolean storedColumnMatches(MapSurfaceCache.Persisted stored) {
            int x = changedPos.getX(), z = changedPos.getZ();
            MapRaster.Sample expected = new MapRaster.Sample();
            MapRaster.sample(level, chunk.chunk, x, z, 1, expected);
            int packed = stored.columns()[(z & 15) * 16 + (x & 15)];
            return MapSurfaceCache.colorId(packed) == expected.color.id
                    && MapSurfaceCache.height(level, packed) == (int) expected.height
                    && MapSurfaceCache.waterDepth(packed) == (int) expected.water;
        }

        private static int colored(MapItemSavedData data) {
            int count = 0;
            for (byte value : data.colors) if ((value & 255) / 4 != 0) count++;
            return count;
        }

        /** Seeds a bounded frontier buffer and north-shading samples using sidecar profiles. */
        private void prepareScannerFrontierProfiles() {
            phase = 7;
            syntheticWritesReady = false;
            releaseTestForceLeases();
            rateScanner = new BlockPos(1_000_384, poolY + 4, 1_000_384);
            ItemStack stack = MapItem.create(level, rateScanner.getX(), rateScanner.getZ(), (byte) 3, true, false);
            rateMap = MapItem.getSavedData(stack, level);
            if (rateMap == null || !CartographicScanner.accepts(level, rateScanner, rateMap))
                throw new AssertionError("scale-3 corner rate fixture map is not accepted");
            rateFrame = new ItemFrame(level, rateScanner.above(), Direction.UP);
            rateFrame.setItem(stack);
            rateState = new CartographicScanner.State();
            rateState.frame = rateFrame;
            int scale = 1 << rateMap.scale;
            int origin = MapScanOrder.origin(rateScanner.getX(), rateMap.centerX, scale)
                    | MapScanOrder.origin(rateScanner.getZ(), rateMap.centerZ, scale) << 7;
            if (origin != 0) throw new AssertionError("rate fixture did not select the corner origin: " + origin);
            BlockPos packetSupport = new BlockPos(chunk.pos.getMinBlockX() + 8, poolY + 5, chunk.pos.getMinBlockZ() + 8);
            setFixture(packetSupport, Blocks.STONE.defaultBlockState());
            packetFrame = new ItemFrame(level, packetSupport.above(), Direction.UP);
            packetFrame.setItem(stack.copy());
            if (!level.addFreshEntity(packetFrame)) throw new AssertionError("could not add tracked packet frame");
            BlockPos stackedSupport = packetSupport.offset(2, 0, 0);
            setFixture(stackedSupport, Blocks.STONE.defaultBlockState());
            packetFrameStacked = new ItemFrame(level, stackedSupport.above(), Direction.UP);
            packetFrameStacked.setItem(stack.copy());
            if (!level.addFreshEntity(packetFrameStacked)) throw new AssertionError("could not add stacked packet frame");
            packetProbePlayer = new ServerPlayer(server, level,
                    new com.mojang.authlib.GameProfile(UUID.randomUUID(), "map_surface_probe"), ClientInformation.createDefault());
            packetSink = new TrackingPackets(packetProbePlayer);
            packetProbePlayer.setPos(packetSupport.getX() + 2.5, packetSupport.getY() + 1, packetSupport.getZ() + 2.5);
            if (!level.addFreshEntity(packetProbePlayer)) throw new AssertionError("could not add tracked packet probe player");
            seedFrameViewer(packetFrameStacked);
            rateMap.tickCarriedBy(packetProbePlayer, stack, packetFrameStacked);
            for (int cursor = 0; cursor < MapScanOrder.LENGTH; cursor++) {
                int pixel = MapScanOrder.pixel(cursor, origin);
                if (pixel < 0) continue;
                int px = pixel & 127, pz = pixel >> 7;
                int x = rateMap.centerX + (px - 64) * scale, z = rateMap.centerZ + (pz - 64) * scale;
                if (!level.getWorldBorder().isWithinBounds(new BlockPos(x, rateScanner.getY(), z))) continue;
                gatedChunkKey = ChunkPos.pack(x >> 4, z >> 4);
                break;
            }
            if (gatedChunkKey == Long.MIN_VALUE)
                throw new AssertionError("could not select first map profile for scanner read gate");
            int seededPixels = 0;
            for (int cursor = 0; cursor < MapScanOrder.LENGTH && seededPixels < SCANNER_FRONTIER_SEED; cursor++) {
                int pixel = MapScanOrder.pixel(cursor, origin);
                if (pixel < 0) continue;
                int px = pixel & 127, pz = pixel >> 7;
                int x = rateMap.centerX + (px - 64) * scale, z = rateMap.centerZ + (pz - 64) * scale;
                if (!level.getWorldBorder().isWithinBounds(new BlockPos(x, rateScanner.getY(), z)))
                    throw new AssertionError("rate fixture frontier crossed the world border");
                scannerProfiles.add(new ChunkPos(x >> 4, z >> 4));
                int northZ = pz == 0 ? z : z - scale;
                scannerProfiles.add(new ChunkPos(x >> 4, northZ >> 4));
                seededPixels++;
            }
            int firstTwenty = 0;
            for (int cursor = 0; cursor < MapScanOrder.LENGTH && firstTwenty < 20; cursor++) {
                int pixel = MapScanOrder.pixel(cursor, origin);
                if (pixel < 0) continue;
                int px = pixel & 127, pz = pixel >> 7;
                int x = rateMap.centerX + (px - 64) * scale, z = rateMap.centerZ + (pz - 64) * scale;
                if (!level.getWorldBorder().isWithinBounds(new BlockPos(x, rateScanner.getY(), z))) continue;
                int northZ = pz == 0 ? z : z - scale;
                for (ChunkPos pos : List.of(new ChunkPos(x >> 4, z >> 4), new ChunkPos(x >> 4, northZ >> 4)))
                    if (level.getChunkSource().getChunkNow(pos.x(), pos.z()) == null) firstFrontierUnloaded.add(pos);
                firstTwenty++;
            }
            if (firstTwenty != 20 || firstFrontierUnloaded.isEmpty())
                throw new AssertionError("first 20 map pixels lack an unloaded current/north sidecar sample");
            if (seededPixels != SCANNER_FRONTIER_SEED)
                throw new AssertionError("could not select enough valid scanner frontier pixels: " + seededPixels);
            if (scannerProfiles.isEmpty() || scannerProfiles.size() > 480)
                throw new AssertionError("scanner fixture profile count outside bound: " + scannerProfiles.size());
            List<CompletableFuture<Void>> writes = new ArrayList<>(scannerProfiles.size());
            int[] columns = new int[MapSurfaceCache.COLUMNS];
            for (int i = 0; i < columns.length; i++) columns[i] = 2 | (64 << 6);
            for (ChunkPos pos : scannerProfiles) {
                if (level.getChunkSource().getChunkNow(pos.x(), pos.z()) != null) continue;
                syntheticChunks.add(pos);
                int[] immutable = columns.clone();
                writes.add(MapSurfaceCache.writeStored(level, pos,
                        new MapSurfaceCache.Persisted(MapSurfaceCache.VERSION, true, immutable)));
            }
            if (writes.isEmpty()) throw new AssertionError("scanner frontier unexpectedly has no unloaded chunks");
            if (!syntheticChunks.containsAll(firstFrontierUnloaded))
                throw new AssertionError("a first-20 unloaded scanner sample lacks a synthetic sidecar profile");
            CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new)).whenCompleteAsync((ignored, failure) -> {
                if (failure != null) { fail("synthetic profile writes failed: " + failure.getClass().getSimpleName()); return; }
                syntheticWritesReady = true;
            }, server);
        }

        private void runCornerTraversalProbe() {
            if (!cornerTraversalStarted) {
                ItemStack completedStack = MapItem.create(level, rateScanner.getX(), rateScanner.getZ(), (byte) 3, true, false);
                rateMap = MapItem.getSavedData(completedStack, level);
                if (rateMap == null) throw new AssertionError("could not create precolored corner traversal map");
                int origin = MapScanOrder.origin(rateScanner.getX(), rateMap.centerX, 8)
                        | MapScanOrder.origin(rateScanner.getZ(), rateMap.centerZ, 8) << 7;
                if (origin != 0) throw new AssertionError("precolored traversal map lost corner origin: " + origin);
                Arrays.fill(rateMap.colors, (byte) 4);
                rateFrame.setItem(completedStack);
                rateState.frame = rateFrame;
                cornerTraversalStarted = true;
                return;
            }
            if (rateState.cursor < MapScanOrder.PIXELS) {
                int oldRadial = rateState.radialCursor;
                CartographicScanner.work(level, rateScanner, rateState);
                if (rateState.radialCursor <= oldRadial)
                    throw new AssertionError("fully precolored scanner made no radial progress");
                int expectedCursor = 0;
                for (int radial = 0; radial < rateState.radialCursor; radial++)
                    if (MapScanOrder.pixel(radial, rateState.origin) >= 0) expectedCursor++;
                if (rateState.cursor != expectedCursor)
                    throw new AssertionError("precolored scanner cursor must count valid pixels before radial="
                            + rateState.radialCursor + ": expected=" + expectedCursor + ", actual=" + rateState.cursor);
                if (++cornerTraversalTicks > 20)
                    throw new AssertionError("precolored corner traversal exceeded 20 ticks: cursor=" + rateState.cursor
                            + ", radial=" + rateState.radialCursor);
                return;
            }
            if (rateState.cursor != MapScanOrder.PIXELS)
                throw new AssertionError("precolored corner traversal ended at cursor=" + rateState.cursor);
            checks.add("corner_work_cursor_counts_only_valid_pixels_through_16384_completion");
            if (packetCadenceTicks != 10)
                throw new AssertionError("native map packet cadence expected 10 changed-color ticks, got " + packetCadenceTicks);
            checks.add("native_map_color_packet_available_each_changed_work_tick");
            checks.add("scanner_frontier_sidecar_profiles_invalidated_after_probe");
            releaseTestForceLeases();
            cleanupScannerFixture();
            if (Boolean.getBoolean("gv2.scannerOnly")) { terrainTicks = 0; phase = 10; }
            else prepareRealRoundTrip();
        }

        private void runTerrainPipelineProbe() {
            if (terrainTicks++ == 0) {
                rateScanner = new BlockPos(2_000_384, poolY + 4, 2_000_384);
                var stack = MapItem.create(level, rateScanner.getX(), rateScanner.getZ(), (byte) 4, true, false);
                rateMap = MapItem.getSavedData(stack, level);
                rateFrame = new ItemFrame(level, rateScanner.above(), Direction.UP);
                rateFrame.setItem(stack);
                rateState = new CartographicScanner.State(); rateState.frame = rateFrame;
                return;
            }
            int before = colored(rateMap);
            CartographicScanner.work(level, rateScanner, rateState);
            int added = colored(rateMap) - before;
            terrainMaxPixels = Math.max(terrainMaxPixels, added);
            terrainMaxHeld = Math.max(terrainMaxHeld, rateState.held.size());
            if (added > 20 || rateState.held.size() > 4)
                throw new AssertionError("terrain prefetch exceeded pixel/chunk bounds: " + added + "/" + rateState.held.size());
            int prefix = 0;
            for (int radial = 0; radial < rateState.radialCursor; radial++) {
                int pixel = MapScanOrder.pixel(radial, rateState.origin);
                if (pixel < 0) continue;
                if ((rateMap.colors[pixel] & 255) / 4 == 0)
                    throw new AssertionError("terrain generation left an unpainted inner pixel");
                prefix++;
            }
            if (prefix != colored(rateMap)) throw new AssertionError("terrain generation painted outside the radial prefix");
            if (colored(rateMap) >= 40) {
                if (terrainMaxHeld != 4) throw new AssertionError("terrain did not use the bounded four-chunk pipeline: " + terrainMaxHeld);
                checks.add("missing_terrain_pipeline_paints_radially_and_holds_at_most_four_chunks");
                cleanupScannerFixture();
                terrainTicks = 0; phase = 13;
            } else if (terrainTicks > 300) throw new AssertionError("terrain prefetch pipeline made no progress");
        }

        private void runScannerRateTick() {
            if (!packetViewerTracked) {
                if (!PlayerLookup.tracking(packetFrameStacked).contains(packetProbePlayer)) {
                    if (++warmupTicks > 30) throw new AssertionError("packet probe player did not track both map frames: "
                            + describePacketTracking());
                    return;
                }
                packetViewerTracked = true;
            }
            long start = System.nanoTime();
            int cursorBefore = rateState.cursor, radialBefore = rateState.radialCursor;
            int loadedBefore = level.getChunkSource().getLoadedChunksCount();
            Set<Long> forcedBefore = new HashSet<>();
            for (long key : level.getForceLoadedChunks()) forcedBefore.add(key);
            int colorsBefore = colored(rateMap);
            boolean worked = CartographicScanner.work(level, rateScanner, rateState);
            long elapsed = System.nanoTime() - start;
            int advanced = rateState.cursor - cursorBefore;
            int coloredDelta = colored(rateMap) - colorsBefore;
            if (advanced > 0 && !worked) throw new AssertionError("scanner advanced pixels without reporting work");
            if (coloredDelta > 0) queuePacketFramesForThisTick();
            if (rateState.held.size() != 0) {
                throw new AssertionError("cache-prefetched scanner fell back to chunk tickets: "
                        + describeScannerFallback(cursorBefore, radialBefore, loadedBefore));
            }
            int loadedAfter = level.getChunkSource().getLoadedChunksCount();
            Set<Long> forcedAfter = new HashSet<>();
            for (long key : level.getForceLoadedChunks()) forcedAfter.add(key);
            if (loadedAfter != loadedBefore || !forcedAfter.equals(forcedBefore))
                throw new AssertionError("one CartographicScanner.work call changed loaded/force chunks: loaded="
                        + loadedBefore + "->" + loadedAfter + " force=" + forcedBefore.size() + "->" + forcedAfter.size());
            for (ChunkPos pos : syntheticChunks)
                if (level.getChunkSource().getChunkNow(pos.x(), pos.z()) != null)
                    throw new AssertionError("unforced synthetic profile chunk loaded during scanner check: " + pos);
            if (!scannerGateReleased) {
                if (!MapSurfaceStorageReadGate.isHolding()) {
                    if (coloredDelta != 0 || rateState.cursor != cursorAtGate)
                        throw new AssertionError("scanner advanced before the delayed frontier read was held");
                    if (++warmupTicks > 30) throw new AssertionError("scanner did not intercept the delayed frontier read");
                    return;
                }
                if (rateState.cursor != cursorAtGate)
                    throw new AssertionError("scanner prefix moved across the held first profile");
                if (coloredDelta != 0)
                    throw new AssertionError("scanner painted beyond a delayed radial-front pixel: " + coloredDelta);
                gatedTicks++;
                if (gatedTicks == 4) {
                    if (packetCadenceTicks != 0)
                        throw new AssertionError("unchanged gated map sent color patches: " + packetCadenceTicks);
                    MapSurfaceStorageReadGate.release();
                    scannerGateReleased = true;
                    rateCursorBase = rateState.cursor;
                    rateColorBase = colored(rateMap);
                    measuredTicks = 0;
                }
                return;
            }
            if (measuredTicks == 0 && coloredDelta == 0) {
                if (++warmupTicks > 30) throw new AssertionError("released radial-front profile did not become ready");
                return;
            }
            if (advanced < 0 || coloredDelta != 20)
                throw new AssertionError("scanner rate tick expected 20 new colors, got cursor=" + advanced + ", colors=" + coloredDelta);
            if (measuredTicks == 0) {
                rateCursorBase = cursorBefore; rateColorBase = colorsBefore;
            }
            measuredTicks++;
            benchmarkNanos += elapsed;
            if (packetCadenceTicks != measuredTicks - 1)
                throw new AssertionError("native map color packet cadence missed an active work tick: " + packetCadenceTicks);
            int radialPixels = 0;
            for (int radial = 0; radial < rateState.radialCursor; radial++) {
                int pixel = MapScanOrder.pixel(radial, rateState.origin);
                if (pixel < 0) continue;
                if ((rateMap.colors[pixel] & 255) / 4 == 0)
                    throw new AssertionError("unpainted pixel inside the radial prefix: " + pixel);
                radialPixels++;
            }
            if (radialPixels != colored(rateMap))
                throw new AssertionError("pixels painted outside the radial prefix: " + radialPixels + "/" + colored(rateMap));
            if (rateState.cursor < rateCursorBase || colored(rateMap) - rateColorBase != measuredTicks * 20)
                throw new AssertionError("scanner prefix regressed or map colors did not grow by exactly 20 per tick");
            if (measuredTicks == 10) {
                if (rateState.cursor <= cursorAtGate)
                    throw new AssertionError("scanner prefix did not catch up after releasing delayed profile");
                checks.add("cartographic_scanner_work_api_20_pixels_per_tick_after_pending_frontier_for_10_ticks");
                checks.add("scanner_paints_strict_pixel_radial_prefix_even_when_first_profile_is_delayed");
                checks.add("unloaded_sidecar_profiles_used_without_chunk_load_or_ticket_growth");
                clearSyntheticProfiles(); phase = 9;
            }
        }

        private void queuePacketFramesForThisTick() {
            var id = packetFrame.getItem().get(net.minecraft.core.component.DataComponents.MAP_ID);
            packetSink.sent.clear();
            // Persisted marker IDs can be stale after entity reload. The loaded copy must still update.
            var frames = ((dev.govnoshevanie2.mixin.CartographerBagTrackingAccess) rateMap).gv2$mapFrames();
            var marker = new net.minecraft.world.level.saveddata.maps.MapFrame(packetFrameStacked.blockPosition(), 0, Integer.MAX_VALUE);
            frames.put(marker.getId(), marker);
            MapSurfaceCache.queueFrameMapUpdate(level, id, packetFrame, rateMap);
            packetExpected = true;
        }

        private String describePacketTracking() {
            ChunkPos first = packetFrame == null ? null : packetFrame.chunkPosition();
            ChunkPos second = packetFrameStacked == null ? null : packetFrameStacked.chunkPosition();
            var view = packetProbePlayer.getChunkTrackingView();
            return "serverPlayer=" + server.getPlayerList().getPlayers().contains(packetProbePlayer)
                    + ", levelPlayer=" + level.players().contains(packetProbePlayer)
                    + ", view=" + view
                    + ", firstChunk=" + first + "/inView=" + (first != null && view.isInViewDistance(first.x(), first.z()))
                    + "/pending=" + (first != null && packetProbePlayer.connection.chunkSender.isPending(first.pack()))
                    + "/tracking=" + PlayerLookup.tracking(packetFrame).contains(packetProbePlayer)
                    + ", secondChunk=" + second + "/inView=" + (second != null && view.isInViewDistance(second.x(), second.z()))
                    + "/pending=" + (second != null && packetProbePlayer.connection.chunkSender.isPending(second.pack()))
                    + "/tracking=" + PlayerLookup.tracking(packetFrameStacked).contains(packetProbePlayer);
        }

        private void seedFrameViewer(ItemFrame frame) {
            Object tracked = ((MapSurfaceChunkMapAccessor) level.getChunkSource().chunkMap)
                    .gv2$getEntityMap().get(frame.getId());
            if (tracked == null) throw new AssertionError("native entity tracker missing packet frame " + frame.getId());
            ((MapSurfaceTrackedEntityAccessor) tracked).gv2$getSeenBy().add(packetProbePlayer.connection);
        }

        private void clearFrameViewer(ItemFrame frame) {
            if (frame == null) return;
            Object tracked = ((MapSurfaceChunkMapAccessor) level.getChunkSource().chunkMap)
                    .gv2$getEntityMap().get(frame.getId());
            if (tracked != null && packetProbePlayer != null)
                ((MapSurfaceTrackedEntityAccessor) tracked).gv2$getSeenBy().remove(packetProbePlayer.connection);
        }

        private void verifyMapPacketFromPreviousTick() {
            var expectedId = packetFrame.getItem().get(net.minecraft.core.component.DataComponents.MAP_ID);
            long colorPatches = packetSink.sent.stream()
                    .filter(ClientboundMapItemDataPacket.class::isInstance)
                    .map(ClientboundMapItemDataPacket.class::cast)
                    .filter(packet -> packet.mapId().equals(expectedId))
                    .filter(packet -> packet.colorPatch().isPresent()).count();
            if (colorPatches != 1)
                throw new AssertionError("changed scanner map expected one captured color packet at the copied frame, got " + colorPatches);
            packetCadenceTicks++;
            packetExpected = false;
            packetSink.sent.clear();
        }

        private String describeScannerFallback(int cursorBefore, int radialBefore, int loadedBefore) {
            int pixel = MapScanOrder.pixel(rateState.radialCursor, rateState.origin);
            String pixelDetail = "none";
            if (pixel >= 0) {
                int px = pixel & 127, pz = pixel >> 7;
                int scale = 1 << rateMap.scale;
                int x = rateMap.centerX + (px - 64) * scale, z = rateMap.centerZ + (pz - 64) * scale;
                int northZ = pz == 0 ? z : z - scale;
                ChunkPos current = new ChunkPos(x >> 4, z >> 4), north = new ChunkPos(x >> 4, northZ >> 4);
                var currentStatus = MapRaster.sampleCached(level, x, z, scale, new MapRaster.Sample());
                var northStatus = MapRaster.sampleCached(level, x, northZ, scale, new MapRaster.Sample());
                pixelDetail = "pixel=" + pixel + "(px=" + px + ",pz=" + pz + ")"
                        + " currentBlock=(" + x + "," + z + ")/chunk=" + current
                        + "/cache=" + currentStatus + "/loaded=" + (level.getChunkSource().getChunkNow(current.x(), current.z()) != null)
                        + "/seeded=" + scannerProfiles.contains(current) + "/synthetic=" + syntheticChunks.contains(current)
                        + " northBlock=(" + x + "," + northZ + ")/chunk=" + north
                        + "/cache=" + northStatus + "/loaded=" + (level.getChunkSource().getChunkNow(north.x(), north.z()) != null)
                        + "/seeded=" + scannerProfiles.contains(north) + "/synthetic=" + syntheticChunks.contains(north);
            }
            List<String> held = new ArrayList<>();
            for (long key : rateState.held.keySet()) {
                ChunkPos pos = ChunkPos.unpack(key);
                held.add(pos + "{loaded=" + (level.getChunkSource().getChunkNow(pos.x(), pos.z()) != null)
                        + ",seeded=" + scannerProfiles.contains(pos)
                        + ",synthetic=" + syntheticChunks.contains(pos) + "}");
            }
            return "tick=" + ticks + " warmup=" + warmupTicks + " measured=" + measuredTicks
                    + " cursor=" + cursorBefore + "->" + rateState.cursor
                    + " radial=" + radialBefore + "->" + rateState.radialCursor
                    + " loaded=" + loadedBefore + "->" + level.getChunkSource().getLoadedChunksCount()
                    + " colors=" + colored(rateMap) + " held=" + held + " " + pixelDetail;
        }

        private void clearSyntheticProfiles() {
            syntheticWritesReady = false;
            List<CompletableFuture<Void>> writes = new ArrayList<>(syntheticChunks.size());
            for (ChunkPos pos : syntheticChunks)
                writes.add(MapSurfaceCache.writeStored(level, pos,
                        new MapSurfaceCache.Persisted(MapSurfaceCache.VERSION, false, new int[0])));
            CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new)).whenCompleteAsync((ignored, failure) -> {
                if (failure != null) fail("synthetic profile cleanup writes failed: " + failure.getClass().getSimpleName());
                else syntheticCleanupComplete = true;
                syntheticWritesReady = true;
            }, server);
        }

        private void prepareRealRoundTrip() {
            releaseTestForceLeases();
            ChunkPos target = new ChunkPos(16, 0);
            chunk = new LevelChunkRef(level.getChunk(target.x(), target.z()), target);
            if (!level.getForceLoadedChunks().contains(target.pack())) {
                level.setChunkForced(target.x(), target.z(), true);
                testForceLeases.add(target);
            }
            phase = 11;
        }

        private void cleanupScannerFixture() {
            clearFrameViewer(packetFrame);
            clearFrameViewer(packetFrameStacked);
            if (packetProbePlayer != null) {
                stopMapTracking(packetFrame);
                stopMapTracking(packetFrameStacked);
                if (!packetProbePlayer.isRemoved()) packetProbePlayer.discard();
                packetProbePlayer = null;
            }
            if (rateState != null) rateState.close(level);
            if (rateFrame != null && !rateFrame.isRemoved()) rateFrame.discard();
            if (packetFrame != null && !packetFrame.isRemoved()) packetFrame.discard();
            if (packetFrameStacked != null && !packetFrameStacked.isRemoved()) packetFrameStacked.discard();
            rateFrame = packetFrame = packetFrameStacked = null;
            packetSink = null;
            packetExpected = packetViewerTracked = false;
            restoreFixture();
            if (!syntheticCleanupComplete && !syntheticChunks.isEmpty()) {
                List<CompletableFuture<Void>> writes = new ArrayList<>(syntheticChunks.size());
                for (ChunkPos pos : syntheticChunks)
                    writes.add(MapSurfaceCache.writeStored(level, pos,
                            new MapSurfaceCache.Persisted(MapSurfaceCache.VERSION, false, new int[0])));
                var cleanup = CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new));
                server.managedBlock(cleanup::isDone);
                cleanup.join();
                syntheticCleanupComplete = true;
            }
        }

        private void stopMapTracking(ItemFrame frame) {
            if (frame == null || frame.getItem().isEmpty()) return;
            MapItemSavedData data = MapItem.getSavedData(frame.getItem(), level);
            if (data != null) data.tickCarriedBy(packetProbePlayer, ItemStack.EMPTY, null);
        }

        private void prepareRawBackfillFixture() {
            int x = chunk.pos.getMinBlockX(), z = chunk.pos.getMinBlockZ();
            if (level.getChunkSource().getChunkNow(chunk.pos.x(), chunk.pos.z()) != chunk.chunk)
                throw new AssertionError("raw-backfill fixture chunk was not retained while capturing expected values");
            realExpected.clear();
            for (int mapScale = 0; mapScale <= 4; mapScale++) {
                int scale = 1 << mapScale;
                MapRaster.Sample expected = new MapRaster.Sample();
                MapRaster.sample(level, chunk.chunk, x, z, scale, expected);
                MapRaster.Sample copy = new MapRaster.Sample();
                copy.color = expected.color; copy.height = expected.height; copy.water = expected.water;
                realExpected.add(copy);
            }
            checks.add("real_full_chunk_expected_values_captured_all_scales");
            writeRawBackfillFixture();
        }

        private void writeRawBackfillFixture() {
            JsonObject fixture = new JsonObject();
            fixture.addProperty("status", "PREPARED_BACKFILL");
            fixture.addProperty("chunk_x", chunk.pos.x()); fixture.addProperty("chunk_z", chunk.pos.z());
            JsonArray expected = new JsonArray();
            for (MapRaster.Sample sample : realExpected) {
                JsonObject item = new JsonObject();
                item.addProperty("color", sample.color.id); item.addProperty("height", sample.height);
                item.addProperty("water", sample.water); expected.add(item);
            }
            fixture.add("real_unloaded_expected", expected);
            preRestartProbe = snapshotProbeProgress();
            fixture.add("pre_restart_probe", preRestartProbe.deepCopy());
            try {
                Files.createDirectories(roundTripFixture.toAbsolutePath().getParent());
                Files.writeString(roundTripFixture, new GsonBuilder().setPrettyPrinting().create().toJson(fixture));
                releaseTestForceLeases();
                JsonObject prepared = new JsonObject();
                prepared.addProperty("status", "PREPARED_BACKFILL");
                prepared.addProperty("phase", phase);
                prepared.add("pre_restart_probe", preRestartProbe.deepCopy());
                Files.writeString(RESULT, new GsonBuilder().setPrettyPrinting().create().toJson(prepared));
                done = true;
                System.out.println("GV2_MAP_SURFACE_CACHE_PROBE raw-backfill fixture prepared; clean restart required");
                server.halt(false);
            } catch (Exception error) { fail("round-trip fixture write failed: " + error.getClass().getSimpleName()); }
        }

        private JsonObject snapshotProbeProgress() {
            JsonObject snapshot = new JsonObject();
            snapshot.add("checks", new GsonBuilder().create().toJsonTree(checks));
            snapshot.addProperty("ticks", ticks);
            snapshot.addProperty("phase", phase);
            snapshot.addProperty("scanner_work_10_ticks_elapsed_nanos", benchmarkNanos);
            snapshot.addProperty("unloaded_profile_fixture_count", syntheticChunks.size());
            snapshot.addProperty("scanner_frontier_seeded_pixels", SCANNER_FRONTIER_SEED);
            snapshot.addProperty("first_20_pixels_unloaded_profile_count", firstFrontierUnloaded.size());
            snapshot.addProperty("unloaded_profile_fixture_is_synthetic", true);
            snapshot.addProperty("scanner_rate_warmup_ticks", warmupTicks);
            snapshot.addProperty("scanner_rate_measured_ticks", measuredTicks);
            snapshot.addProperty("scanner_rate_gated_ticks", gatedTicks);
            snapshot.addProperty("native_map_color_packet_ticks", packetCadenceTicks);
            snapshot.addProperty("corner_traversal_ticks", cornerTraversalTicks);
            snapshot.addProperty("corner_traversal_final_cursor", rateState == null ? 0 : rateState.cursor);
            return snapshot;
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private void configureBackfillTarget(JsonObject fixture) {
            int x = fixture.get("chunk_x").getAsInt(), z = fixture.get("chunk_z").getAsInt();
            if (x != 16 || z != 0) throw new IllegalStateException("raw-backfill fixture must target chunk 16,0");
            var data = level.getDataStorage().computeIfAbsent((SavedDataType) MapSurfaceBackfillTypeAccessor.gv2$getType());
            backfillProgress = (MapSurfaceBackfillProgressAccessor) data;
            backfillProgress.gv2$setVersion(2);
            backfillProgress.gv2$getRegions().clear();
            backfillProgress.gv2$getRegions().add("r.0.0.mca");
            backfillProgress.gv2$setRegion(0);
            backfillProgress.gv2$setChunk(16);
            // Hold the real runner until the probe has observed the invalid profile as MISSING.
            backfillProgress.gv2$setComplete(true);
            backfillProgress.gv2$markDirty();
            ChunkPos target = new ChunkPos(x, z);
            MapSurfaceCache.writeStored(level, target,
                    new MapSurfaceCache.Persisted(MapSurfaceCache.VERSION, false, new int[0]))
                    .whenCompleteAsync((ignored, failure) -> {
                if (failure != null) phase12InitFailure = failure.getClass().getSimpleName();
                else phase12InvalidationComplete = true;
                System.out.println("GV2_MAP_SURFACE_CACHE_PROBE phase12 test invalidation "
                        + (phase12InitFailure == null ? "complete" : "failed=" + phase12InitFailure));
            }, server);
        }

        private void validateRealUnloadedRoundTrip() {
            int chunkX = 16, chunkZ = 0;
            if (phase12InitFailure != null) throw new AssertionError("could not invalidate test sidecar: " + phase12InitFailure);
            if (!phase12InvalidationComplete) return;
            if (level.getChunkSource().getChunkNow(chunkX, chunkZ) != null)
                throw new AssertionError("real round-trip chunk unexpectedly loaded after restart");
            int loadedBefore = level.getChunkSource().getLoadedChunksCount();
            int x = chunkX * 16, z = chunkZ * 16;
            phase12Ticks++;
            boolean ready = true;
            boolean missing = false;
            StringBuilder states = new StringBuilder();
            for (int mapScale = 0; mapScale <= 4; mapScale++) {
                MapRaster.Sample cached = new MapRaster.Sample();
                var result = MapRaster.sampleCached(level, x, z, 1 << mapScale, cached);
                if (mapScale != 0) states.append(',');
                states.append(mapScale).append(':').append(result);
                if (result == MapRaster.CacheResult.MISSING) { missing = true; ready = false; continue; }
                if (result != MapRaster.CacheResult.READY) { ready = false; continue; }
                MapRaster.Sample expected = realExpected.get(mapScale);
                if (cached.color.id != expected.color.id || Double.compare(cached.height, expected.height) != 0
                        || Double.compare(cached.water, expected.water) != 0)
                    throw new AssertionError("real unloaded sidecar differs after restart at scale " + mapScale);
            }
            phase12LastResults = states.toString();
            if (loadedBefore != level.getChunkSource().getLoadedChunksCount()
                    || level.getChunkSource().getChunkNow(chunkX, chunkZ) != null)
                throw new AssertionError("real unloaded profile lookup loaded a chunk");
            backfillSawMissing |= missing;
            if (backfillSawMissing && !backfillGateReadStarted) {
                backfillGateReadStarted = true;
                phase12StoredReads++;
                MapSurfaceCache.readStored(level, new ChunkPos(chunkX, chunkZ)).whenCompleteAsync((stored, failure) -> {
                    if (failure != null) phase12StoredSummary = "failure=" + failure.getClass().getSimpleName();
                    else {
                        var value = stored == null ? null : stored.orElse(null);
                        phase12StoredSummary = value == null ? "stored=null" : "stored{version=" + value.version()
                                + ",complete=" + value.complete() + ",columns=" + value.columns().length + "}";
                    }
                    backfillGateReadComplete = true;
                    System.out.println("GV2_MAP_SURFACE_CACHE_PROBE phase12 before backfill "
                            + phase12StoredSummary + " cache=" + phase12LastResults
                            + " loaded=" + (level.getChunkSource().getChunkNow(chunkX, chunkZ) != null));
                }, server);
            }
            if (backfillSawMissing && backfillGateReadComplete && !backfillReleased) {
                backfillProgress.gv2$setComplete(false);
                backfillProgress.gv2$markDirty();
                backfillReleased = true;
                checks.add("observed_missing_before_releasing_raw_nbt_backfill");
            }
            if (!ready && (phase12Ticks == 1 || phase12Ticks % 50 == 0))
                System.out.println("GV2_MAP_SURFACE_CACHE_PROBE phase12 waiting tick=" + phase12Ticks
                        + " cache=" + phase12LastResults + " stored=" + phase12StoredSummary
                        + " loaded=" + (level.getChunkSource().getChunkNow(chunkX, chunkZ) != null));
            if (ready) {
                if (!backfillSawMissing) throw new AssertionError("raw backfill became READY without observing MISSING");
                checks.add("raw_backfill_missing_to_ready_without_chunk_load_all_scales");
                checks.add("real_unloaded_profile_lookup_did_not_load_chunk");
                try {
                    JsonObject fixture = JsonParser.parseString(Files.readString(roundTripFixture)).getAsJsonObject();
                    fixture.addProperty("status", "COMPLETE");
                    Files.writeString(roundTripFixture, new GsonBuilder().setPrettyPrinting().create().toJson(fixture));
                } catch (Exception error) { throw new AssertionError("could not mark round-trip fixture complete", error); }
                finish();
            }
        }

        private void fail(String reason) {
            failures.add(reason);
            System.err.println("GV2_MAP_SURFACE_CACHE_PROBE_FAIL " + reason);
        }

        private void finish() {
            if (done) return;
            done = true;
            try { cleanupScannerFixture(); }
            catch (Throwable cleanupError) { fail("scanner fixture cleanup failed: " + cleanupError.getClass().getSimpleName()); }
            try { releaseTestForceLeases(); }
            catch (Throwable cleanupError) { fail("chunk force-load cleanup failed: " + cleanupError.getClass().getSimpleName()); }
            JsonObject report = new JsonObject();
            report.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            report.add("checks", new GsonBuilder().create().toJsonTree(checks));
            report.add("failures", new GsonBuilder().create().toJsonTree(failures));
            report.addProperty("ticks", ticks);
            report.addProperty("phase", phase);
            report.addProperty("scanner_work_10_ticks_elapsed_nanos", benchmarkNanos);
            report.addProperty("unloaded_profile_fixture_count", syntheticChunks.size());
            report.addProperty("scanner_frontier_seeded_pixels", SCANNER_FRONTIER_SEED);
            report.addProperty("first_20_pixels_unloaded_profile_count", firstFrontierUnloaded.size());
            report.addProperty("unloaded_profile_fixture_is_synthetic", true);
            report.addProperty("scanner_rate_warmup_ticks", warmupTicks);
            report.addProperty("scanner_rate_measured_ticks", measuredTicks);
            report.addProperty("scanner_rate_gated_ticks", gatedTicks);
            report.addProperty("native_map_color_packet_ticks", packetCadenceTicks);
            report.addProperty("terrain_pipeline_max_held_chunks", terrainMaxHeld);
            report.addProperty("terrain_pipeline_max_pixels_per_tick", terrainMaxPixels);
            report.addProperty("real_restart_roundtrip_validated", phase == 12 && failures.isEmpty());
            if (!preRestartProbe.isEmpty()) report.add("pre_restart_probe", preRestartProbe.deepCopy());
            JsonObject phase11 = new JsonObject();
            phase11.addProperty("chunk_loaded_for_capture", chunk != null
                    && level.getChunkSource().getChunkNow(chunk.pos.x(), chunk.pos.z()) == chunk.chunk);
            phase11.addProperty("expected_scales_captured", realExpected.size());
            report.add("phase11_diagnostic", phase11);
            JsonObject phase12 = new JsonObject();
            phase12.addProperty("ticks", phase12Ticks);
            phase12.addProperty("stored_reads", phase12StoredReads);
            phase12.addProperty("last_cache_results", phase12LastResults);
            phase12.addProperty("pre_backfill_stored", phase12StoredSummary);
            phase12.addProperty("saw_missing", backfillSawMissing);
            phase12.addProperty("invalidation_complete", phase12InvalidationComplete);
            phase12.addProperty("initialization_failure", phase12InitFailure == null ? "" : phase12InitFailure);
            phase12.addProperty("released_backfill", backfillReleased);
            report.add("phase12_diagnostic", phase12);
            try {
                Files.createDirectories(RESULT.toAbsolutePath().getParent());
                Files.writeString(RESULT, new GsonBuilder().setPrettyPrinting().create().toJson(report));
            } catch (Exception error) { System.err.println("GV2_MAP_SURFACE_CACHE_RESULT_WRITE_FAILED " + error); }
            System.out.println("GV2_MAP_SURFACE_CACHE_PROBE " + report);
            server.halt(false);
        }
    }

    private record LevelChunkRef(net.minecraft.world.level.chunk.LevelChunk chunk, ChunkPos pos) {}
}
