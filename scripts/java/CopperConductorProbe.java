package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Disposable runtime regression for the four-block copper conductor chain. */
public final class CopperConductorProbe implements ModInitializer {
    private static final int CHUNK_X = -38;
    private static final int CHUNK_Z = 30;
    private static final int X = -600;
    private static final int Z = CHUNK_Z * 16 + 9;
    private static final int MAX_WAIT = 120;
    private static final Path RESULT = Path.of("../.tools/copper-conductor-result.json");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final List<String> checks = new ArrayList<>();
        private final List<String> failures = new ArrayList<>();
        private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
        private final ChunkPos fixtureChunk = new ChunkPos(CHUNK_X, CHUNK_Z);
        private final long fixtureChunkKey = fixtureChunk.pack();
        private LongOpenHashSet oldNetworkTickets;
        private CopperNetworks.Network network;
        private BlockPos heart;
        private BlockPos core;
        private BlockPos drill;
        private BlockPos copper;
        private int ticks;
        private int age;
        private int phase;
        private boolean forcedBefore;
        private boolean fixtureWritten;
        private boolean done;

        Session(MinecraftServer server) {
            this.server = server;
            this.level = server.overworld();
        }

        void start() {
            forcedBefore = level.getForceLoadedChunks().contains(fixtureChunkKey);
            if (!forcedBefore) level.setChunkForced(CHUNK_X, CHUNK_Z, true);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) {
                    fail("server stopped before the copper conductor probe completed");
                    finish();
                }
            });
            System.out.println("GV2_COPPER_CONDUCTOR_PROBE waiting for fixture chunk");
        }

        private void tick(MinecraftServer tickingServer) {
            if (done || tickingServer != server) return;
            if (++ticks > 240) {
                fail("probe timed out after 240 ticks");
                finish();
                return;
            }
            try {
                if (phase == 0) {
                    if (level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z) == null) return;
                    placeFixture();
                    phase = 1;
                    return;
                }
                if (phase == 1) {
                    checkConnectedComponent();
                    return;
                }
                if (phase == 2) {
                    checkCleanupComplete();
                }
            } catch (Throwable error) {
                fail(error.getClass().getSimpleName() + ": " + error.getMessage());
                finish();
            }
        }

        private void placeFixture() {
            network = CopperNetworks.get(level);
            if (network == null) throw new IllegalStateException("CopperNetworks not initialized");
            oldNetworkTickets = new LongOpenHashSet(network.installedTickets);
            int y = level.getMaxY() - 2;
            heart = new BlockPos(X, y, Z);
            core = heart.east();
            drill = core.east();
            copper = drill.east();
            List<BlockPos> positions = List.of(heart, core, drill, copper);
            for (BlockPos pos : positions) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                    throw new IllegalStateException("fixture block is not already loaded: " + pos);
                }
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() || level.getBlockEntity(pos) != null
                        || network.data.nodes.containsKey(pos.asLong())
                        || network.data.terminals.containsKey(pos.asLong())) {
                    throw new IllegalStateException("fixture position is occupied/stale: " + pos + " = " + state);
                }
                originals.put(pos.immutable(), state);
            }
            BlockPos miningTarget = core.below();
            if (!level.getBlockState(miningTarget).isAir()) {
                throw new IllegalStateException("high-y no-power mining guard is occupied: " + miningTarget);
            }

            fixtureWritten = true;
            level.setBlock(heart, Content.MECHANISM_HEART.defaultBlockState(), 2);
            level.setBlock(core, Content.MINER_CORE.defaultBlockState(), 2);
            level.setBlock(drill, Content.LIVING_DRILL.defaultBlockState(), 2);
            level.setBlock(copper, Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState(), 2);
            checks.add("four-block-fixture-written-at-high-y-with-no-source");
        }

        private void checkConnectedComponent() {
            age++;
            CopperNetworks.Component component = network.members.get(heart.asLong());
            if (component == null || component.dirty || component.hearts != 1 || component.nodes.size() != 4) {
                if (age >= MAX_WAIT) throw new IllegalStateException("four connected nodes did not rebuild within " + MAX_WAIT + " ticks");
                return;
            }
            if (age < 20) return;
            require(network.members.get(core.asLong()) == component
                            && network.members.get(drill.asLong()) == component
                            && network.members.get(copper.asLong()) == component,
                    "heart, miner core, living drill, and copper block share one component");
            require(component.cores.contains(core.asLong())
                            && component.endpoints.containsKey(core.asLong()),
                    "miner core remains registered as a consuming endpoint");
            require(component.voltage == 0 && CopperNetworks.voltage(level, core) == 0,
                    "fixture has no energy supply");
            require(level.getBlockState(core.below()).isAir(),
                    "unpowered core does not mine the air-only high-y fixture");
            checks.add("four-node-network-stable-for-20-server-ticks");
            removeFixture();
            phase = 2;
        }

        private void removeFixture() {
            for (BlockPos pos : List.of(heart, core, drill, copper)) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                }
            }
            fixtureWritten = false;
            checks.add("temporary-conductor-fixture-removed");
        }

        private void checkCleanupComplete() {
            if (level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z) == null) return;
            boolean gone = true;
            for (BlockPos pos : List.of(heart, core, drill, copper)) {
                gone &= !network.data.nodes.containsKey(pos.asLong())
                        && !network.data.terminals.containsKey(pos.asLong())
                        && network.members.get(pos.asLong()) == null;
            }
            boolean ticketsRestored = oldNetworkTickets.equals(network.installedTickets);
            if (gone && ticketsRestored) {
                checks.add("temporary-network-nodes-and-forceload-tickets-removed");
                finish();
            } else if (ticks > 240) {
                throw new IllegalStateException("network cleanup did not finish; gone=" + gone + ", ticketsRestored=" + ticketsRestored);
            }
        }

        private void require(boolean passed, String name) {
            if (!passed) throw new AssertionError(name);
            checks.add(name);
        }

        private void fail(String message) {
            failures.add(message);
            System.err.println("GV2_COPPER_CONDUCTOR_PROBE_FAIL " + message);
        }

        private void finish() {
            if (done) return;
            done = true;
            if (fixtureWritten) {
                for (var entry : originals.entrySet()) {
                    BlockPos pos = entry.getKey();
                    if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null) {
                        level.setBlock(pos, entry.getValue(), 2);
                    }
                }
                fixtureWritten = false;
            }
            if (!forcedBefore && level.getForceLoadedChunks().contains(fixtureChunkKey)) {
                level.setChunkForced(CHUNK_X, CHUNK_Z, false);
            }
            JsonObject result = new JsonObject();
            result.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            result.add("checks", new Gson().toJsonTree(checks));
            result.add("failures", new Gson().toJsonTree(failures));
            try {
                Files.writeString(RESULT, result.toString());
            } catch (Exception error) {
                System.err.println("GV2_COPPER_CONDUCTOR_RESULT_WRITE_FAILED " + error);
            }
            System.out.println("GV2_COPPER_CONDUCTOR_PROBE " + result);
        }
    }
}
