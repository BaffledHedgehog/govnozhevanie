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
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native piston/repeater regression probe across a copper-network invalidation and rebuild. */
public final class CopperPistonRebuildProbe implements ModInitializer {
    private static final int PISTON_X = -520, Y = 250, Z = 500;
    private static final Path RESULT = Path.of("../.tools/copper-piston-rebuild-result.json");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            boolean[] started = {false};
            ServerTickEvents.END_SERVER_TICK.register(current -> {
                if (!started[0] && current == server && Files.exists(Path.of("../.tools/redstone-dust-result.json"))) {
                    started[0] = true;
                    new Session(server).start();
                }
            });
        });
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
        private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        private CopperNetworks.Network network;
        private boolean wasForced, written, done;
        private int ticks, phase;

        Session(MinecraftServer server) { this.server = server; level = server.overworld(); }
        void start() {
            wasForced = level.getForceLoadedChunks().contains(chunkKey());
            if (!wasForced) level.setChunkForced(PISTON_X >> 4, Z >> 4, true);
            ServerTickEvents.END_LEVEL_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) { failures.add("server stopped before probe completed"); finish(); }
            });
            System.out.println("GV2_COPPER_PISTON_REBUILD waiting for fixture chunk");
        }

        private void tick(ServerLevel ticking) {
            if (done || ticking != level) return;
            if (++ticks > 240) { failures.add("probe timeout at phase " + phase); finish(); return; }
            try {
                if (level.getChunkSource().getChunkNow(PISTON_X >> 4, Z >> 4) == null) return;
                if (!written) { prepare(); return; }
                settle();
                switch (phase) {
                    case 0 -> startFirstNativePulse();
                    case 1 -> waitFirstExtension();
                    case 2 -> startFirstRetraction();
                    case 3 -> waitFirstRetraction();
                    case 4 -> invalidateAndPowerWhileDirty();
                    case 5 -> waitDirtyExtension();
                    case 6 -> waitRebuildAndPreservedPower();
                    case 7 -> startFinalRetraction();
                    case 8 -> waitFinalRetraction();
                    default -> finish();
                }
            } catch (Throwable error) {
                failures.add(error.getClass().getSimpleName() + ": " + error.getMessage()); finish();
            }
        }

        private void prepare() {
            network = CopperNetworks.get(level);
            if (network == null) throw new IllegalStateException("CopperNetworks not initialized");
            for (BlockPos pos : fixture()) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                    throw new IllegalStateException("fixture chunk unloaded at " + pos);
                if (network.data.nodes.containsKey(pos.asLong()) || network.data.terminals.containsKey(pos.asLong()))
                    throw new IllegalStateException("stale copper data at " + pos);
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() || level.getBlockEntity(pos) != null)
                    throw new IllegalStateException("fixture occupied at " + pos + " = " + state);
                originals.put(pos.immutable(), state);
            }
            BlockState copper = Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState();
            level.setBlock(heart(), Content.MECHANISM_HEART.defaultBlockState(), 3);
            level.setBlock(chain(), copper, 3);
            level.setBlock(conductor(), copper, 3);
            level.setBlock(piston(), Blocks.PISTON.defaultBlockState()
                    .setValue(PistonBaseBlock.FACING, Direction.EAST), 3);
            level.setBlock(repeater(), Blocks.REPEATER.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST), 3);
            for (int x = PISTON_X - 3; x <= PISTON_X + 5; x++)
                level.setBlock(new BlockPos(x, Y - 1, Z), Blocks.STONE.defaultBlockState(), 3);
            for (int x = PISTON_X + 1; x <= PISTON_X + 3; x++)
                level.setBlock(new BlockPos(x, Y, Z), Blocks.LODESTONE.defaultBlockState(), 3);
            level.setBlock(torchClock(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            written = true;
        }

        private void startFirstNativePulse() {
            if (!cleanHeartComponent()) return;
            require(!isExtended() && !level.getBlockState(repeater()).getValue(BlockStateProperties.POWERED),
                    "initial repeater clock starts off and piston retracted");
            level.setBlock(torchClock(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(clockInput(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            phase = 1;
        }

        private void waitFirstExtension() {
            if (!level.getBlockState(repeater()).getValue(BlockStateProperties.POWERED) || !isExtended()) return;
            if (level.getBlockState(new BlockPos(PISTON_X + 4, Y, Z)).is(Blocks.MOVING_PISTON)) return;
            require(level.getBlockState(new BlockPos(PISTON_X + 4, Y, Z)).is(Blocks.LODESTONE),
                    "native repeater powers piston and pushes the three-lodestone line");
            require(level.getSignal(conductor(), Direction.WEST) == 15,
                    "unpowered copper network preserves repeater power through its conductor");
            phase = 2;
        }

        private void startFirstRetraction() {
            level.setBlock(clockInput(), Blocks.AIR.defaultBlockState(), 3);
            phase = 3;
        }

        private void waitFirstRetraction() {
            if (level.getBlockState(repeater()).getValue(BlockStateProperties.POWERED) || isExtended()) return;
            require(level.getBlockState(new BlockPos(PISTON_X + 4, Y, Z)).is(Blocks.LODESTONE),
                    "repeater clock retracts piston without pulling lodestones");
            phase = 4;
        }

        private void invalidateAndPowerWhileDirty() {
            var before = network.members.get(conductor().asLong());
            if (!cleanHeartComponent() || before == null) return;
            BlockState changedCopper = Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState();
            level.setBlock(conductor(), changedCopper, 3);
            var dirty = network.members.get(conductor().asLong());
            require(dirty != null && dirty.dirty,
                    "changing conductor insulation marks the connected component dirty before rebuild");
            level.setBlock(clockInput(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            level.setBlock(repeater(), Blocks.REPEATER.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)
                    .setValue(BlockStateProperties.POWERED, true), 3);
            require(level.getSignal(conductor(), Direction.WEST) == 15,
                    "native repeater signal remains 15 through a dirty copper network");
            level.updateNeighborsAt(repeater(), Blocks.REPEATER);
            phase = 5;
        }

        private void waitDirtyExtension() {
            if (!isExtended()) return;
            if (level.getBlockState(piston().east()).is(Blocks.MOVING_PISTON)) return;
            require(level.getBlockState(piston().east()).is(Blocks.PISTON_HEAD)
                            && level.getBlockState(new BlockPos(PISTON_X + 4, Y, Z)).is(Blocks.LODESTONE),
                    "piston extends while network topology rebuilds");
            phase = 6;
        }

        private void waitRebuildAndPreservedPower() {
            var component = network.members.get(conductor().asLong());
            if (component == null || component.dirty) return;
            require(level.getSignal(conductor(), Direction.WEST) == 15,
                    "native repeater power remains 15 after the copper rebuild");
            require(isExtended(), "piston remains extended after the copper rebuild");
            phase = 7;
        }

        private void startFinalRetraction() {
            level.setBlock(clockInput(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(repeater(), Blocks.REPEATER.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST), 3);
            level.updateNeighborsAt(repeater(), Blocks.REPEATER);
            phase = 8;
        }

        private void waitFinalRetraction() {
            if (isExtended() || level.getBlockState(repeater()).getValue(BlockStateProperties.POWERED)) return;
            require(!level.getBlockState(repeater()).getValue(BlockStateProperties.POWERED),
                    "repeater clock retracts piston after the copper rebuild");
            require(network.members.get(conductor().asLong()) != null
                            && !network.members.get(conductor().asLong()).dirty,
                    "fixture copper component is clean at completion");
            finish();
        }

        private boolean cleanHeartComponent() {
            var component = network.members.get(heart().asLong());
            return component != null && !component.dirty && component.hearts > 0;
        }
        private boolean isExtended() {
            var state = level.getBlockState(piston());
            if (state.is(Blocks.MOVING_PISTON)) return true;
            if (!state.is(Blocks.PISTON)) throw new IllegalStateException("Unexpected piston base: " + state);
            return state.getValue(BlockStateProperties.EXTENDED);
        }
        private void settle() {
            for (int i = 0; i < 8 && (network.rebuild != null || !network.seeds.isEmpty()); i++) network.tick();
        }
        private void require(boolean condition, String check) {
            if (!condition) throw new AssertionError(check);
            checks.add(check);
        }
        private void finish() {
            if (done) return;
            done = true;
            if (written) for (var entry : originals.entrySet())
                if (level.getChunkSource().getChunkNow(entry.getKey().getX() >> 4, entry.getKey().getZ() >> 4) != null)
                    level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (network != null) for (int i = 0; i < 12; i++) network.tick();
            if (!wasForced) level.setChunkForced(PISTON_X >> 4, Z >> 4, false);
            JsonObject result = new JsonObject();
            result.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            result.add("checks", new Gson().toJsonTree(checks));
            result.add("failures", new Gson().toJsonTree(failures));
            try { Files.writeString(RESULT, result.toString()); }
            catch (Exception error) { failures.add("result write: " + error); }
            System.out.println("GV2_COPPER_PISTON_REBUILD " + result);
        }

        private long chunkKey() { return new ChunkPos(PISTON_X >> 4, Z >> 4).pack(); }
        private BlockPos piston() { return new BlockPos(PISTON_X, Y, Z); }
        private BlockPos conductor() { return new BlockPos(PISTON_X - 1, Y, Z); }
        private BlockPos chain() { return new BlockPos(PISTON_X - 1, Y, Z + 1); }
        private BlockPos heart() { return new BlockPos(PISTON_X - 1, Y, Z + 2); }
        private BlockPos repeater() { return new BlockPos(PISTON_X - 2, Y, Z); }
        private BlockPos clockInput() { return new BlockPos(PISTON_X - 3, Y, Z); }
        private BlockPos torchClock() { return new BlockPos(PISTON_X - 3, Y, Z + 2); }
        private List<BlockPos> fixture() {
            var positions = new ArrayList<BlockPos>();
            positions.addAll(List.of(piston(), conductor(), chain(), heart(), repeater(), clockInput(), torchClock()));
            for (int x = PISTON_X - 3; x <= PISTON_X + 5; x++) {
                positions.add(new BlockPos(x, Y - 1, Z));
                if (x > PISTON_X && x <= PISTON_X + 5) positions.add(new BlockPos(x, Y, Z));
            }
            return positions.stream().distinct().toList();
        }
    }
}
