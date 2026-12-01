package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.nbt.NbtOps;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Opt-in runtime regression for native map-frame scanning, async edge loading, and copper budgeting. */
public final class CartographicScannerProbe implements ModInitializer {
    private static final int MAX_TICKS = 1000;
    private static final Path RESULT = Path.of(System.getProperty("gv2.scannerOutput", "../.tools/cartographic-scanner-result.json"));

    @Override public void onInitialize() {
        if (System.getProperty("gv2.scannerOutput") == null) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        final MinecraftServer server;
        final ServerLevel level;
        final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        final List<ChunkPos> forced = new ArrayList<>();
        final LongOpenHashSet wasForced = new LongOpenHashSet();
        final List<BlockPos> fixture = new ArrayList<>();
        int ticks, phase;
        BlockPos scanner, heart, rod;
        ItemFrame frame;
        CartographicScanner.State state;
        CopperNetworks.Network network;
        CopperNetworks.Component component;
        MapItemSavedData firstMap;
        int lastCursor, idleWait;
        int edgeX, edgeZ;
        boolean done, fixtureWritten, firstPaintChecked;

        Session(MinecraftServer server) { this.server = server; level = server.overworld(); }

        void start() {
            try {
                network = CopperNetworks.get(level);
                for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
                    ChunkPos chunk = new ChunkPos(x, z);
                    forced.add(chunk);
                    if (level.getForceLoadedChunks().contains(chunk.pack())) wasForced.add(chunk.pack());
                    else level.setChunkForced(x, z, true);
                }
                ServerTickEvents.END_SERVER_TICK.register(this::tick);
                ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                    if (stopping == server && !done) fail("server stopped before the scanner probe completed");
                    finish();
                });
                System.out.println("GV2_CARTOGRAPHIC_SCANNER_PROBE waiting for the bounded 7x7 fixture area");
            } catch (Throwable error) {
                fail(error.toString());
                finish();
            }
        }

        private void tick(MinecraftServer ticking) {
            if (done || ticking != server) return;
            if (++ticks > MAX_TICKS) { fail("probe timed out after " + MAX_TICKS + " ticks at phase " + phase); finish(); return; }
            try {
                if (phase == 0) { prepareWhenLoaded(); return; }
                if (phase == 1) { scanMapTick(); return; }
                if (phase == 2) { awaitPoweredNetwork(); return; }
                if (phase == 3) { awaitFinishedIdle(); return; }
                if (phase == 4) { awaitNoPower(); }
            } catch (Throwable error) {
                fail(error.getClass().getSimpleName() + ": " + error.getMessage());
                finish();
            }
        }

        private void prepareWhenLoaded() {
            // Crimson's cylinder tests intentionally damage item frames; isolate the map fixture from them.
            if (!Boolean.getBoolean("gv2.scannerStandalone") && !NewContentFixture.nativeGeometryReady) return;
            for (ChunkPos chunk : forced) if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null) return;
            scanner = new BlockPos(8, 80, 8);
            heart = scanner.west(); rod = scanner.east();
            fixture.addAll(List.of(scanner, scanner.above(), heart, rod));
            for (BlockPos pos : fixture) {
                if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                    throw new IllegalStateException("fixture block is occupied: " + pos + " = " + level.getBlockState(pos));
            }

            MapItemStack first = createMap(8, 8);
            firstMap = MapItem.getSavedData(first.stack, level);
            edgeX = (firstMap.centerX + 63 * (1 << firstMap.scale)) >> 4;
            edgeZ = (firstMap.centerZ + 63 * (1 << firstMap.scale)) >> 4;
            require(level.getChunkSource().getChunkNow(edgeX, edgeZ) == null,
                    "map-edge chunk starts missing beyond the forced chunk halo");
            require(firstMap != null && CartographicScanner.accepts(level, scanner, firstMap), "fresh unlocked same-dimension map accepted");
            require(!CartographicScanner.accepts(level, scanner,
                    MapItemSavedData.createFresh(8, 8, (byte) 0, false, false,
                            ResourceKey.create(Registries.DIMENSION, Govnoshevanie2.id("probe_other_dimension")))),
                    "different dimension rejected");
            require(!CartographicScanner.accepts(level, scanner, firstMap.locked()), "locked map rejected");
            require(!CartographicScanner.accepts(level, new BlockPos(10000, scanner.getY(), 10000), firstMap),
                    "scanner outside map bounds rejected");
            require(!CartographicScanner.work(level, scanner, new CartographicScanner.State()), "scanner without a map frame does no work");

            fixtureWritten = true;
            level.setBlock(scanner, Content.CARTOGRAPHIC_SCANNER.defaultBlockState(), 3);
            frame = new ItemFrame(level, scanner.above(), Direction.UP);
            frame.setItem(first.stack);
            if (!level.addFreshEntity(frame)) throw new IllegalStateException("could not add native item frame");
            state = new CartographicScanner.State();
            state.frame = frame;
            checks.add("fixture_map_id=" + first.mapId);
            phase = 1;
        }

        private void scanMapTick() {
            int before = state.cursor;
            boolean worked = CartographicScanner.work(level, scanner, state);
            int advanced = state.cursor - before;
            if (worked) require(advanced <= CartographicScanner.PIXELS_PER_TICK,
                    "each actual raster work tick advances no more than 200 cursor pixels");
            if (worked && !firstPaintChecked) {
                int origin = MapScanOrder.origin(scanner.getX(), firstMap.centerX, 1 << firstMap.scale)
                        | MapScanOrder.origin(scanner.getZ(), firstMap.centerZ, 1 << firstMap.scale) << 7;
                require(firstMap.colors[origin] != 0, "first work tick paints the pixel containing the scanner");
                require(firstMap.colors[64 + 64 * 128] == 0, "distant map center is not painted before the scanner neighborhood");
                var encoded = CartographicScanner.State.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow();
                var restored = CartographicScanner.State.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
                require(restored.origin == origin && restored.radialCursor == state.radialCursor
                        && restored.cursor == state.cursor, "partial scanner origin and radial progress survive save/load");
                state.close(level); state = restored; firstPaintChecked = true;
            }
            if (state.cursor < 16384) return;
            require(state.cursor == 16384, "fresh map raster reaches completion");
            require(level.getChunkSource().getChunkNow(edgeX, edgeZ) != null,
                    "asynchronous edge request reaches a FULL chunk before scanning finishes");
            int edgePixels = 0;
            for (int px = 120; px < 128; px++) for (int pz = 120; pz < 128; pz++)
                if ((firstMap.colors[px + pz * 128] & 255) != 0) edgePixels++;
            require(edgePixels > 0, "pixels in the initially missing edge chunk are painted after loading");

            try {
                var encoded = CartographicScanner.State.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow();
                var restored = CartographicScanner.State.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
                require(restored.mapId == state.mapId && restored.cursor == state.cursor && restored.lastWork == state.lastWork,
                        "saved scanner progress survives an NBT codec round trip");
            } catch (Throwable error) { throw new IllegalStateException("scanner NBT round trip failed", error); }
            checks.add("initial_map_cursor=" + state.cursor + ",edge_pixels=" + edgePixels);

            var legacyMap = createMap(8, 8);
            frame.setItem(legacyMap.stack);
            var legacyColors = MapItem.getSavedData(legacyMap.stack, level);
            legacyColors.updateColor(64, 64, (byte) 4);
            var oldTag = new net.minecraft.nbt.CompoundTag();
            oldTag.putInt("map", legacyMap.mapId); oldTag.putInt("cursor", 16384);
            var legacy = CartographicScanner.State.CODEC.parse(NbtOps.INSTANCE, oldTag).getOrThrow();
            legacy.frame = frame;
            require(CartographicScanner.work(level, scanner, legacy) && legacy.cursor <= CartographicScanner.PIXELS_PER_TICK
                    && legacyColors.colors[legacy.origin] != 0 && legacyColors.colors[64 + 64 * 128] == 4,
                    "legacy center-based progress migrates to scanner origin without clearing existing map colors");
            legacy.close(level);

            // The next phase uses only the real network tick path; never call work() directly here.
            MapItemStack powered = createMap(8, 8);
            frame.setItem(powered.stack);
            var data = network.data;
            state = new CartographicScanner.State(powered.mapId, 0, -1L);
            data.scanners.put(scanner.asLong(), state);
            data.setDirty();
            level.setBlock(heart, Content.MECHANISM_HEART.defaultBlockState(), 3);
            level.setBlock(rod, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.WEST)
                    .setValue(BlockStateProperties.POWERED, true), 3);
            fixture.add(heart); fixture.add(rod);
            phase = 2;
        }

        private void awaitPoweredNetwork() {
            component = network.members.get(scanner.asLong());
            if (component == null || component.dirty || component.hearts != 1 || !component.endpoints.containsKey(rod.asLong())) return;
            if (component.voltage != 990 || state.cursor == 0) return;
            require(component.voltage == 990, "1000-point rod budget spends exactly 10 on one scanner work tick");
            require(state.cursor > 0 && state.cursor <= CartographicScanner.PIXELS_PER_TICK,
                    "real copper network advanced scanner pixels within the 200-pixel cap");
            state.cursor = 16384;
            phase = 3;
            idleWait = 0;
        }

        private void awaitFinishedIdle() {
            var source = level.getBlockState(rod);
            if (!source.getValue(BlockStateProperties.POWERED))
                level.setBlock(rod,source.setValue(BlockStateProperties.POWERED,true),3);
            if (++idleWait < 24) return;
            component = network.members.get(scanner.asLong());
            if (component == null || component.dirty || component.voltage != 1000) return;
            require(component.voltage == 1000, "completed map leaves the full 1000-point budget idle");
            require(frame.isAlive(), "scanner input frame survives repeated charged-circuit contact checks");
            state.cursor = 0;
            lastCursor = state.cursor;
            var unpowered = level.getBlockState(rod).setValue(BlockStateProperties.POWERED, false);
            level.setBlock(rod, unpowered, 3);
            phase = 4;
            idleWait = 0;
        }

        private void awaitNoPower() {
            component = network.members.get(scanner.asLong());
            if (component == null || component.dirty || component.voltage != 0) return;
            require(state.cursor == lastCursor, "unpowered scanner receives no work and no 50-point miner charge");
            checks.add("no_power_voltage=" + component.voltage);
            finish();
        }

        private record MapItemStack(net.minecraft.world.item.ItemStack stack, int mapId) {}
        private MapItemStack createMap(int x, int z) {
            var stack = MapItem.create(level, x, z, (byte) 1, false, false);
            return new MapItemStack(stack, stack.get(net.minecraft.core.component.DataComponents.MAP_ID).id());
        }

        private void require(boolean pass, String name) {
            if (!pass) throw new AssertionError(name);
            if (!checks.contains(name)) checks.add(name);
        }
        private void fail(String message) {
            failures.add(message);
            System.err.println("GV2_CARTOGRAPHIC_SCANNER_PROBE_FAIL " + message);
        }
        private void finish() {
            if (done) return;
            done = true;
            if (state != null) checks.add("last_cursor="+state.cursor+",map="+state.mapId
                    +",frame_alive="+(frame!=null&&!frame.isRemoved())+",frame_item="+(frame==null?"none":frame.getItem()));
            try {
                if (state != null) state.close(level);
                if (frame != null && !frame.isRemoved()) frame.discard();
                if (fixtureWritten) for (BlockPos pos : fixture) {
                    if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null)
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }
                if (network != null) for (int i = 0; i < 4; i++) network.tick();
            } catch (Throwable cleanupError) { fail("cleanup: " + cleanupError); }
            for (ChunkPos chunk : forced) if (!wasForced.contains(chunk.pack())) level.setChunkForced(chunk.x(), chunk.z(), false);
            JsonObject result = new JsonObject();
            result.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            result.add("checks", new Gson().toJsonTree(checks));
            result.add("failures", new Gson().toJsonTree(failures));
            try { Files.writeString(RESULT, result.toString()); }
            catch (Exception error) { System.err.println("GV2_CARTOGRAPHIC_SCANNER_RESULT_WRITE_FAILED " + error); }
            System.out.println("GV2_CARTOGRAPHIC_SCANNER_PROBE " + result);
        }
    }
}
