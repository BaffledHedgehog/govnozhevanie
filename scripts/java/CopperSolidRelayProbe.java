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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;

/** Console-only native quasi-connectivity regression probe for powered copper. */
public final class CopperSolidRelayProbe implements ModInitializer {
    private static final int X = -540, Y = 250, Z = 510;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> new Session(server).start());
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
        private CopperNetworks.Network network;
        private boolean wasForced, written, done, copperPhase;
        private int ticks;

        Session(MinecraftServer server) { this.server = server; level = server.overworld(); }
        void start() {
            wasForced = level.getForceLoadedChunks().contains(chunkKey());
            if (!wasForced) level.setChunkForced(X >> 4, Z >> 4, true);
            ServerTickEvents.END_LEVEL_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) finish("FAIL server stopped early");
            });
            System.out.println("GV2_COPPER_SOLID_RELAY waiting chunk=" + (X >> 4) + "," + (Z >> 4));
        }
        private void tick(ServerLevel ticking) {
            if (done || ticking != level) return;
            if (++ticks > 120) { finish("FAIL timeout"); return; }
            if (ticks < 80) return;
            if (level.getChunkSource().getChunkNow(X >> 4, Z >> 4) == null) return;
            try {
                if (!written) { prepare(); return; }
                if (ticks < 82) return;
                if (!copperPhase) testUnpoweredCopper();
                else testNativeRedstoneControl();
            } catch (Throwable error) { finish("FAIL " + error.getClass().getSimpleName() + ": " + error.getMessage()); }
        }
        private void prepare() {
            network = CopperNetworks.get(level);
            if (network == null) throw new IllegalStateException("CopperNetworks unavailable");
            for (BlockPos pos : fixture()) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                    throw new IllegalStateException("unloaded fixture position " + pos);
                if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null
                        || network.data.nodes.containsKey(pos.asLong()) || network.data.terminals.containsKey(pos.asLong()))
                    throw new IllegalStateException("occupied/stale fixture position " + pos + "=" + level.getBlockState(pos));
                originals.put(pos.immutable(), level.getBlockState(pos));
            }
            written = true;
            level.setBlock(heart(), Content.MECHANISM_HEART.defaultBlockState(), 3);
            level.setBlock(copper(), Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState(), 3);
            level.setBlock(lodestone(), Blocks.LODESTONE.defaultBlockState(), 3);
            level.setBlock(piston().below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(piston(), Blocks.PISTON.defaultBlockState()
                    .setValue(PistonBaseBlock.FACING, Direction.SOUTH), 3);
            for (int i = 0; i < 12; i++) network.tick();
            System.out.println("GV2_COPPER_SOLID_RELAY fixture_ready piston=" + piston()
                    + " quasi_air=" + piston().above() + " diagonal_copper=" + copper());
        }

        /** A copper conductor with no heart must leave the piston quasi input inactive. */
        private void testUnpoweredCopper() {
            require(CopperNetworks.voltage(level, copper()) == 0, "heart network starts without supplied power");
            requireNoSignal(Blocks.AIR.defaultBlockState(), "quasi-connectivity air");
            for (BlockState relay : List.of(Blocks.STONE.defaultBlockState(), Blocks.LODESTONE.defaultBlockState(),
                    Blocks.PISTON_HEAD.defaultBlockState(), Blocks.MOVING_PISTON.defaultBlockState()))
                requireNoSignal(relay, "nonreceiver relay " + relay.getBlock());
            testDirectPistonAndDust();
            require(!extended(), "active copper cannot quasi-power the piston from diagonal position");
            set(piston().above(), Blocks.AIR.defaultBlockState());
            set(copper(), Blocks.REDSTONE_BLOCK.defaultBlockState());
            refreshPistonInput(Blocks.REDSTONE_BLOCK);
            copperPhase = true;
        }

        private void requireNoSignal(BlockState quasiCell, String check) {
            set(piston().above(), quasiCell);
            refreshPistonInput(quasiCell.getBlock());
            activateCircuit();
            int voltage = CopperNetworks.voltage(level, copper());
            int weak = level.getSignal(copper(), Direction.EAST);
            int direct = level.getDirectSignal(copper(), Direction.EAST);
            System.out.println("GV2_COPPER_SOLID_RELAY_ROUTE " + check + " voltage=" + voltage
                    + " weak=" + weak + " direct=" + direct);
            require(voltage > 0, "copper remains actively powered before checking " + check);
            require(CopperNetworks.signal(level, copper(), Direction.EAST) == -1,
                    "copper returns vanilla for " + check);
            require(weak == 0 && direct == 0, "copper signal cannot energize " + check);
        }

        private void testDirectPistonAndDust() {
            BlockPos directPiston = copper().below();
            set(directPiston.below(), Blocks.STONE.defaultBlockState());
            activateCircuit();
            set(directPiston, Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.NORTH));
            activateCircuit();
            require(CopperNetworks.voltage(level, copper()) > 0, "copper is powered before direct piston query");
            int direct = CopperNetworks.signal(level, copper(), Direction.UP);
            require(direct == 15, "actual face contact still powers a piston receiver");
            BlockPos dust = copper().above();
            set(dust, Blocks.REDSTONE_WIRE.defaultBlockState());
            activateCircuit();
            require(CopperNetworks.voltage(level, copper()) > 0, "copper is powered before dust query");
            require(CopperNetworks.signal(level, copper(), Direction.DOWN) == 15,
                    "redstone dust retains the explicit full-signal neighbor path");
            System.out.println("GV2_COPPER_SOLID_RELAY_ROUTE direct_piston=" + direct
                    + " dust_signal=" + CopperNetworks.signal(level, copper(), Direction.DOWN));
            set(dust, Blocks.AIR.defaultBlockState());
            activateCircuit();
            set(directPiston, Blocks.AIR.defaultBlockState());
            activateCircuit();
        }

        /** Prove native quasi-connectivity still works with an ordinary redstone source. */
        private void testNativeRedstoneControl() {
            if (!extended()) return;
            require(extended(), "redstone block at the same diagonal position preserves vanilla quasi-connectivity");
            finish("PASS");
        }
        private void refreshPistonInput(net.minecraft.world.level.block.Block source) {
            level.updateNeighborsAt(piston().above(), source);
            level.neighborChanged(piston(), source, null);
        }
        private void activateCircuit() {
            boolean settled = false;
            for (int i = 0; i < 12; i++) {
                network.tick();
                var component = network.members.get(copper().asLong());
                if (component != null && !component.dirty) { settled = true; break; }
            }
            require(settled, "copper component settles within 12 network ticks");
            network.pulse(lodestone());
            network.tick();
            require(CopperNetworks.voltage(level, copper()) > 0,
                    "fresh lodestone pulse restores active copper before query");
        }
        private boolean extended() { return level.getBlockState(piston()).getValue(BlockStateProperties.EXTENDED); }
        private void set(BlockPos pos, BlockState state) { level.setBlock(pos, state, Block.UPDATE_CLIENTS); }
        private void require(boolean value, String check) {
            if (!value) throw new AssertionError(check);
            System.out.println("GV2_COPPER_SOLID_RELAY_CHECK PASS " + check);
        }
        private void finish(String result) {
            if (done) return;
            done = true;
            if (written) for (var entry : originals.entrySet()) {
                BlockPos pos = entry.getKey();
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null)
                    level.setBlock(pos, entry.getValue(), 3);
            }
            if (network != null) for (int i = 0; i < 12; i++) network.tick();
            if (!wasForced && level.getForceLoadedChunks().contains(chunkKey())) level.setChunkForced(X >> 4, Z >> 4, false);
            JsonObject report = new JsonObject();
            report.addProperty("status", result.startsWith("PASS") ? "PASS" : "FAIL");
            report.addProperty("result", result);
            String resultPath = System.getProperty("gv2.copperRelayResult");
            if (resultPath != null && !resultPath.isBlank()) try {
                Files.writeString(Path.of(resultPath), new Gson().toJson(report));
            } catch (Exception error) { System.err.println("GV2_COPPER_SOLID_RELAY result_write_failed=" + error); }
            System.out.println("GV2_COPPER_SOLID_RELAY " + result);
            server.halt(false);
        }
        private long chunkKey() { return new ChunkPos(X >> 4, Z >> 4).pack(); }
        private BlockPos piston() { return new BlockPos(X, Y, Z); }
        private BlockPos heart() { return piston().above().east(2); }
        private BlockPos copper() { return piston().above().east(); }
        private BlockPos lodestone() { return copper().south(); }
        private List<BlockPos> fixture() {
            BlockPos directPiston = copper().below();
            return List.of(piston(), piston().below(), piston().above(), piston().south(), heart(), copper(),
                    lodestone(), directPiston, directPiston.below(), directPiston.relative(Direction.NORTH), copper().above());
        }
    }
}
