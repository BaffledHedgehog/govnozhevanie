package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Disposable bounded native-server probe for multiple hearts in copper components. */
public final class CopperMultiHeartProbe implements ModInitializer {
    private static final int X = -600, Z = 475, Y = 250;
    private static final Path RESULT = Path.of("../.tools/copper-multiheart-result.json");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
        private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        private List<CopperData.Pulse> oldPulses = List.of();
        private MechanismMiner.State oldMiner;
        private final Set<Long> fixtureChunks = new HashSet<>(), previouslyForced = new HashSet<>();
        private CopperNetworks.Network network;
        private boolean written, pulseStarted, done;
        private int ticks;

        Session(MinecraftServer server) { this.server = server; level = server.overworld(); }
        void start() {
            for (BlockPos pos : fixture()) fixtureChunks.add(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
            for (long key : fixtureChunks) {
                if (level.getForceLoadedChunks().contains(key)) previouslyForced.add(key);
                else level.setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), true);
            }
            ServerTickEvents.END_LEVEL_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) { failures.add("server stopped before probe completed"); finish(); }
            });
            System.out.println("GV2_COPPER_MULTIHEART waiting for fixture chunk");
        }

        private void tick(ServerLevel ticking) {
            if (done || ticking != level) return;
            if (++ticks > 240) { failures.add("probe timeout"); finish(); return; }
            try {
                for (long key : fixtureChunks) {
                    if (level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) == null) return;
                }
                if (!written) { prepare(); return; }
                for (int i = 0; i < 8 && (network.rebuild != null || !network.seeds.isEmpty()); i++) network.tick();
                if (!pulseStarted) { verifyMerged(); return; }
                require(CopperNetworks.voltage(level, wire(480)) == 975
                                && network.members.get(heart(475).asLong()).pulses.size() == 1,
                        "one pulse adds 25 while one productive miner tick consumes 50 exactly once");
                splitAndVerify();
                finish();
            } catch (Throwable error) {
                failures.add(error.getClass().getSimpleName() + ": " + error.getMessage()); finish();
            }
        }

        private void prepare() {
            network = CopperNetworks.get(level);
            if (network == null) throw new IllegalStateException("CopperNetworks not initialized");
            oldPulses = List.copyOf(network.data.pulses);
            oldMiner = network.data.miners.get(core().asLong());
            List<BlockPos> positions = fixture();
            for (BlockPos pos : positions) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                    throw new IllegalStateException("fixture spans an unloaded chunk: " + pos);
                if (network.data.nodes.containsKey(pos.asLong()) || network.data.terminals.containsKey(pos.asLong()))
                    throw new IllegalStateException("stale network data at " + pos);
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() || level.getBlockEntity(pos) != null)
                    throw new IllegalStateException("fixture occupied at " + pos + " by " + state);
                originals.put(pos.immutable(), state);
            }
            BlockState copper = Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState();
            level.setBlock(heart(475), Content.MECHANISM_HEART.defaultBlockState(), 3);
            for (int z = 476; z <= 480; z++) level.setBlock(wire(z), copper, 3);
            level.setBlock(heart(481), Content.MECHANISM_HEART.defaultBlockState(), 3);
            for (int z = 482; z <= 485; z++) level.setBlock(wire(z), copper, 3);
            level.setBlock(lodestone(), Blocks.LODESTONE.defaultBlockState(), 3);
            BlockState rod = Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST);
            level.setBlock(rod(478), rod, 3);
            level.setBlock(rod(483), rod, 3);
            level.setBlock(core(), Content.MINER_CORE.defaultBlockState(), 3);
            level.setBlock(target(), Blocks.STONE.defaultBlockState(), 3);
            network.data.miners.put(core().asLong(), new MechanismMiner.State());
            level.setBlock(rod(478), rod.setValue(BlockStateProperties.POWERED, true), 3);
            written = true;
        }

        private void verifyMerged() {
            CopperNetworks.Component component = network.members.get(heart(475).asLong());
            require(component != null && component == network.members.get(heart(481).asLong()),
                    "both hearts belong to one connected component");
            require(component.hearts == 2 && component.nodes.size() == 14,
                    "merged topology counts both hearts and each conductor once; hearts=" + component.hearts
                            + " nodes=" + component.nodes.size());
            requireUniqueMembership("merged network");
            int voltage = CopperNetworks.voltage(level, wire(480));
            require(voltage == 950,
                    "one powered rod supplies 1000 points and one productive miner consumes exactly 50; actual voltage="
                            + voltage + ", cores=" + component.corePositions.length);
            network.pulse(lodestone());
            pulseStarted = true;
        }

        private void splitAndVerify() {
            level.setBlock(wire(480), Blocks.AIR.defaultBlockState(), 3);
            settle();
            CopperNetworks.Component left = network.members.get(heart(475).asLong());
            CopperNetworks.Component right = network.members.get(heart(481).asLong());
            require(left != null && right != null && left != right && left.hearts == 1 && right.hearts == 1,
                    "cut produces two independent heartful components");
            require(left.nodes.size() == 7 && right.nodes.size() == 6,
                    "split component memberships contain unique expected nodes; left=" + left.nodes.size()
                            + " right=" + right.nodes.size());
            requireUniqueMembership("split network");
            level.setBlock(rod(483), Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST)
                    .setValue(BlockStateProperties.POWERED, true), 3);
            settle();
            network.tick(); // A powered port update does not require a topology rebuild.
            int leftVoltage = CopperNetworks.voltage(level, wire(478));
            int rightVoltage = CopperNetworks.voltage(level, wire(483));
            require((leftVoltage == 950 || leftVoltage == 1000) && rightVoltage == 1000
                            && left.rods == 1 && right.rods == 1,
                    "split pieces independently use one powered rod (left may pay one productive 50-point tick); left="
                            + leftVoltage + " right=" + rightVoltage + " rods=" + left.rods + "," + right.rods);
            level.setBlock(heart(481), Blocks.AIR.defaultBlockState(), 3);
            settle();
            require(network.members.get(heart(475).asLong()) != null
                            && network.members.get(wire(483).asLong()) == null
                            && CopperNetworks.signal(level, wire(483)) == -1,
                    "removing the only heart disables the heartless split piece");
        }

        private void settle() {
            for (int i = 0; i < 12 && (network.rebuild != null || !network.seeds.isEmpty()); i++) network.tick();
        }
        private void requireUniqueMembership(String phase) {
            Set<Long> seen = new HashSet<>();
            for (CopperNetworks.Component component : network.components) for (long node : component.nodes) {
                require(seen.add(node), phase + " node appears in only one component");
                require(network.members.get(node) == component, phase + " member index matches its component");
            }
            require(seen.size() == network.members.size(), phase + " component and member index sizes agree");
        }
        private void require(boolean ok, String check) {
            if (!ok) throw new AssertionError(check);
            checks.add(check);
        }
        private void finish() {
            if (done) return;
            done = true;
            if (written) for (var entry : originals.entrySet())
                if (level.getChunkSource().getChunkNow(entry.getKey().getX() >> 4, entry.getKey().getZ() >> 4) != null)
                    level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (network != null) {
                var fixtureKeys = new java.util.HashSet<Long>();
                for (BlockPos pos : fixture()) fixtureKeys.add(pos.asLong());
                network.data.pulses.clear(); network.data.pulses.addAll(oldPulses);
                network.data.miners.remove(core().asLong());
                if (oldMiner != null) network.data.miners.put(core().asLong(), oldMiner);
                for (var component : network.components) component.pulses.removeIf(pulse -> fixtureKeys.contains(pulse.anchor()));
                network.data.setDirty();
                for (int i = 0; i < 12; i++) network.tick();
            }
            for (long key : fixtureChunks) if (!previouslyForced.contains(key)) {
                level.setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), false);
            }
            JsonObject report = new JsonObject();
            report.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            report.add("checks", new Gson().toJsonTree(checks));
            report.add("failures", new Gson().toJsonTree(failures));
            try { Files.writeString(RESULT, report.toString()); }
            catch (Exception error) { failures.add("result write: " + error); }
            System.out.println("GV2_COPPER_MULTIHEART " + report);
        }
        private BlockPos heart(int z) { return new BlockPos(X, Y, z); }
        private BlockPos wire(int z) { return heart(z); }
        private BlockPos rod(int z) { return new BlockPos(X - 1, Y, z); }
        private BlockPos lodestone() { return new BlockPos(X - 1, Y, 480); }
        private BlockPos core() { return new BlockPos(X + 1, Y, 479); }
        private BlockPos target() { return new BlockPos(X - 2, Y - 1, 476); }
        private List<BlockPos> fixture() {
            var positions = new ArrayList<BlockPos>();
            positions.add(heart(475)); positions.add(heart(481));
            for (int z = 476; z <= 485; z++) positions.add(wire(z));
            positions.add(lodestone()); positions.add(rod(478)); positions.add(rod(483));
            positions.add(core()); positions.add(target());
            return positions.stream().distinct().toList();
        }
    }
}
