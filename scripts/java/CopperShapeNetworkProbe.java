package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Disposable, single-chunk runtime checks for copper contact topology and grate flow. */
public final class CopperShapeNetworkProbe implements ModInitializer {
    private static final int CHUNK_X = -38;
    private static final int CHUNK_Z = 30;
    private static final int X = -600;
    private static final int Z = 485;
    private static final Path RESULT = Path.of("../.tools/copper-shapes-result.json");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final List<String> checks = new ArrayList<>();
        private final List<String> failures = new ArrayList<>();
        private final Map<BlockPos, BlockState> originalStates = new LinkedHashMap<>();
        private final LinkedHashSet<BlockPos> fixture = new LinkedHashSet<>();
        private Set<Long> originalNetworkTickets = Set.of();
        private CopperNetworks.Network fixtureNetwork;
        private boolean wasForced;
        private int ticks;
        private boolean done;

        Session(MinecraftServer server) {
            this.server = server;
            this.level = server.overworld();
            int y = level.getMaxY() - 5;
            fixture.add(heart(y));
            fixture.add(grate(y));
            fixture.add(wireA(y));
            fixture.add(wireB(y));
            fixture.add(drill(y));
            fixture.add(rod(y));
        }

        void start() {
            long key = new ChunkPos(CHUNK_X, CHUNK_Z).pack();
            wasForced = level.getForceLoadedChunks().contains(key);
            if (!wasForced) level.setChunkForced(CHUNK_X, CHUNK_Z, true);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) {
                    fail("server stopped before the copper shape probe completed");
                    finish();
                }
            });
            System.out.println("GV2_COPPER_SHAPES waiting for forced fixture chunk " + CHUNK_X + "," + CHUNK_Z);
        }

        private void tick(MinecraftServer tickingServer) {
            if (done || tickingServer != server) return;
            if (++ticks > 200) {
                fail("forced fixture chunk did not load within 200 ticks");
                finish();
                return;
            }
            if (level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z) == null) return;
            // Avoid CopperNetworks' periodic lightning contact scan while the temporary source is active.
            if (level.getGameTime() % 10 == 0) return;
            try {
                runFixture();
                checks.add("single-chunk copper shape and grate-flow fixture completed");
            } catch (Throwable error) {
                error.printStackTrace();
                fail(error.getClass().getSimpleName() + ": " + error.getMessage());
            } finally {
                finish();
            }
        }

        private void runFixture() throws Exception {
            int y = level.getMaxY() - 5;
            var network = CopperNetworks.get(level);
            if (network == null) throw new IllegalStateException("CopperNetworks has not initialized this world");
            fixtureNetwork = network;
            originalNetworkTickets = Set.copyOf(network.data.tickets);
            for (BlockPos pos : fixture) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                    throw new IllegalStateException("fixture includes an unloaded position: " + pos);
                }
                if (network.data.nodes.containsKey(pos.asLong()) || network.data.terminals.containsKey(pos.asLong())) {
                    throw new IllegalStateException("stale copper data occupies fixture position: " + pos);
                }
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() || level.getBlockEntity(pos) != null) {
                    throw new IllegalStateException("fixture position is occupied: " + pos + " = " + state);
                }
                originalStates.put(pos.immutable(), state);
            }
            ensureNoNearbyEntities(y);

            BlockState copper = Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState();
            BlockState poweredRod = Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.UP)
                    .setValue(BlockStateProperties.POWERED, true);
            level.setBlock(heart(y), Content.MECHANISM_HEART.defaultBlockState(), 3);
            level.setBlock(grate(y), Blocks.COPPER_GRATE.weathering().unaffected().defaultBlockState(), 3);
            level.setBlock(wireA(y), copper, 3);
            level.setBlock(wireB(y), copper, 3);
            level.setBlock(drill(y), Content.LIVING_DRILL.defaultBlockState(), 3);
            level.setBlock(rod(y), poweredRod, 3);
            settle(network);
            require(CopperNetworks.voltage(level, heart(y)) == 1000,
                    "powered rod supplies 1000 points upstream of the grate");
            require(CopperNetworks.voltage(level, grate(y)) == 1
                            && CopperNetworks.voltage(level, wireA(y)) == 1
                            && CopperNetworks.voltage(level, drill(y)) == 1,
                    "grate limits downstream copper and living drill to one point");

            level.setBlock(grate(y), copper, 3);
            settle(network);
            require(CopperNetworks.voltage(level, drill(y)) == 1000,
                    "replacing the grate with full copper restores unlimited downstream capacity");

            BlockState oxidized = Blocks.COPPER_BLOCK.weathering().oxidized().defaultBlockState();
            level.setBlock(wireA(y), oxidized, 3);
            settle(network);
            require(CopperNetworks.voltage(level, drill(y)) == 0 && CopperNetworks.signal(level, drill(y)) == -1,
                    "fully oxidized copper disconnects the downstream network");

            BlockState waxedWeathered = Blocks.COPPER_BLOCK.waxed().weathered().defaultBlockState();
            level.setBlock(wireA(y), waxedWeathered, 3);
            settle(network);
            require(CopperContacts.isInsulated(waxedWeathered)
                            && CopperNetworks.voltage(level, drill(y)) == 1000,
                    "waxed weathered copper reconnects and remains insulated");

            BlockState slabBase = Blocks.CUT_COPPER_SLAB.weathering().unaffected().defaultBlockState();
            BlockState slabTop = slabBase
                    .setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP);
            BlockState slabBottom = slabBase
                    .setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
            level.setBlock(wireA(y), slabTop, 3);
            level.setBlock(wireB(y), slabBottom, 3);
            settle(network);
            require(CopperNetworks.voltage(level, drill(y)) == 0,
                    "top and bottom slab side faces do not connect across a zero-area seam");
            level.setBlock(wireB(y), slabTop, 3);
            settle(network);
            require(CopperNetworks.voltage(level, drill(y)) == 1000,
                    "matching top slab side faces reconnect the circuit");

            BlockState persistedState = level.getBlockState(wireA(y));
            CopperData.Node node = network.data.nodes.get(wireA(y).asLong());
            if (node == null) throw new IllegalStateException("slab node was not persisted in CopperData");
            var registryOps = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
            var encoded = CopperData.CODEC.encodeStart(registryOps, network.data).getOrThrow();
            var decoded = CopperData.CODEC.parse(registryOps, encoded).getOrThrow();
            CopperData.Node restored = decoded.nodes.get(wireA(y).asLong());
            require(restored != null && persistedState.equals(restored.state())
                            && CopperContacts.sameTopology(persistedState, restored.state()),
                    "CopperData codec preserves persisted slab BlockState shape with registry ops");
        }

        private void ensureNoNearbyEntities(int y) {
            var bounds = new net.minecraft.world.phys.AABB(X - 1, y - 1, Z - 1, X + 6, y + 3, Z + 2);
            for (Entity entity : level.getEntitiesOfClass(Entity.class, bounds, candidate -> !candidate.isRemoved())) {
                throw new IllegalStateException("an entity occupies the temporary circuit area: " + entity.getType());
            }
        }

        private void settle(CopperNetworks.Network network) {
            for (int i = 0; i < 8; i++) network.tick();
        }

        private void require(boolean passed, String name) {
            if (!passed) throw new AssertionError(name);
            checks.add(name);
        }

        private void fail(String message) {
            failures.add(message);
            System.err.println("GV2_COPPER_SHAPES_FAIL " + message);
        }

        private void finish() {
            if (done) return;
            done = true;
            for (var entry : originalStates.entrySet()) {
                try {
                    BlockPos pos = entry.getKey();
                    if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
                            && !level.getBlockState(pos).equals(entry.getValue())) {
                        level.setBlock(pos, entry.getValue(), 3);
                    }
                } catch (Throwable error) {
                    error.printStackTrace();
                    failures.add("cleanup block " + entry.getKey() + ": " + error.getClass().getSimpleName()
                            + ": " + error.getMessage());
                }
            }
            try {
                var network = CopperNetworks.get(level);
                if (network != null) {
                    for (int i = 0; i < 12; i++) network.tick();
                    if (network == fixtureNetwork) {
                        for (long ticket : network.data.tickets) {
                            if (!originalNetworkTickets.contains(ticket)) {
                                throw new IllegalStateException("temporary copper fixture left a chunk ticket: " + ChunkPos.unpack(ticket));
                            }
                        }
                    }
                }
            } catch (Throwable error) {
                error.printStackTrace();
                failures.add("cleanup network tickets: " + error.getClass().getSimpleName() + ": " + error.getMessage());
            } finally {
                long key = new ChunkPos(CHUNK_X, CHUNK_Z).pack();
                try {
                    if (!wasForced && level.getForceLoadedChunks().contains(key)) {
                        level.setChunkForced(CHUNK_X, CHUNK_Z, false);
                    }
                } catch (Throwable error) {
                    error.printStackTrace();
                    failures.add("cleanup force flag: " + error.getClass().getSimpleName() + ": " + error.getMessage());
                }
                writeResult();
            }
        }

        private void writeResult() {
            JsonObject result = new JsonObject();
            result.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            result.add("checks", new Gson().toJsonTree(checks));
            result.add("failures", new Gson().toJsonTree(failures));
            try {
                Files.writeString(RESULT, result.toString());
            } catch (Exception error) {
                error.printStackTrace();
                System.err.println("GV2_COPPER_SHAPES_RESULT_WRITE_FAILED " + error);
            }
            System.out.println("GV2_COPPER_SHAPES " + result);
        }

        private static BlockPos heart(int y) { return new BlockPos(X, y, Z); }
        private static BlockPos grate(int y) { return new BlockPos(X + 1, y, Z); }
        private static BlockPos wireA(int y) { return new BlockPos(X + 2, y, Z); }
        private static BlockPos wireB(int y) { return new BlockPos(X + 3, y, Z); }
        private static BlockPos drill(int y) { return new BlockPos(X + 4, y, Z); }
        private static BlockPos rod(int y) { return new BlockPos(X, y + 1, Z); }
    }
}
