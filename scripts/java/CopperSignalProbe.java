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
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Disposable server probe for five-tick copper pulses and actuator isolation. */
public final class CopperSignalProbe implements ModInitializer {
    private static final int CHUNK_X = -38, CHUNK_Z = 30, X = -600, Z = 485;
    private static final Path RESULT = Path.of("../.tools/copper-signal-result.json");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
        private final List<Integer> pulseVoltages = new ArrayList<>();
        private final List<String> failures = new ArrayList<>();
        private final List<BlockPos> fixture = new ArrayList<>();
        private CopperNetworks.Network network;
        private boolean wasForced, fixtureWritten, done, pulseStarted;
        private int ticks, waitTicks;

        Session(MinecraftServer server) { this.server = server; this.level = server.overworld(); }

        void start() {
            long key = new ChunkPos(CHUNK_X, CHUNK_Z).pack();
            wasForced = level.getForceLoadedChunks().contains(key);
            if (!wasForced) level.setChunkForced(CHUNK_X, CHUNK_Z, true);
            ServerTickEvents.END_LEVEL_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) { fail("server stopped before probe completed"); finish(); }
            });
            System.out.println("GV2_COPPER_SIGNAL waiting for fixture chunk " + CHUNK_X + "," + CHUNK_Z);
        }

        private void tick(ServerLevel tickingLevel) {
            if (done || tickingLevel != level) return;
            if (++ticks > 240) { fail("probe timed out after 240 ticks"); finish(); return; }
            try {
                if (level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z) == null) return;
                if (!fixtureWritten) { prepare(); return; }
                if (!pulseStarted) {
                    if (++waitTicks < 12) return;
                    require(CopperNetworks.voltage(level, heart()) == 0, "pulse fixture begins unpowered");
                    // Native piston events create their pulse after the level clock advances.
                    network.pulse(lodestone());
                    pulseStart = level.getGameTime();
                    pulseStarted = true;
                    network.tick();
                }
                long age = level.getGameTime() - pulseStart;
                if (age >= 0 && age <= 4) {
                    int voltage = CopperNetworks.voltage(level, copper());
                    pulseVoltages.add(voltage);
                    require(voltage > 0, "copper signal remains present on pulse tick " + age);
                    require(level.getBlockState(ironTrapdoor()).getValue(BlockStateProperties.OPEN), "iron trapdoor stays powered on pulse tick " + age);
                    require(!level.getBlockState(copperDoor()).getValue(BlockStateProperties.OPEN), "copper door stays closed on pulse tick " + age);
                    require(!level.getBlockState(copperTrapdoor()).getValue(BlockStateProperties.OPEN), "copper trapdoor stays closed on pulse tick " + age);
                    require(level.getBlockState(torch()).getValue(BlockStateProperties.LIT) == (age < 2),
                            "redstone torch follows native two-tick delay on pulse tick " + age);
                    require(level.getBlockState(lamp()).getValue(BlockStateProperties.LIT), "redstone lamp stays lit on pulse tick " + age);
                } else if (age == 5) {
                    require(CopperNetworks.voltage(level, copper()) == 0, "pulse expires after five ticks");
                    require(!level.getBlockState(ironTrapdoor()).getValue(BlockStateProperties.OPEN), "iron trapdoor closes after pulse");
                    require(!level.getBlockState(copperDoor()).getValue(BlockStateProperties.OPEN), "copper door stays closed after pulse");
                } else if (age == 7) {
                    require(level.getBlockState(torch()).getValue(BlockStateProperties.LIT), "redstone torch relights after pulse");
                } else if (age == 9) {
                    require(!level.getBlockState(lamp()).getValue(BlockStateProperties.LIT), "redstone lamp follows native four-tick off delay");
                    level.setBlock(copperDoor().north(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
                    require(level.getBlockState(copperDoor()).getValue(BlockStateProperties.OPEN), "ordinary redstone still opens copper doors");
                    finish();
                }
            } catch (Throwable error) {
                fail(error.getClass().getSimpleName() + ": " + error.getMessage()); finish();
            }
        }

        private long pulseStart;
        private void prepare() {
            network = CopperNetworks.get(level);
            if (network == null) throw new IllegalStateException("CopperNetworks not initialized");
            int y = level.getMaxY() - 8;
            fixture.addAll(List.of(heart(y), grate(y), copper(y), lodestone(), lamp(), ironTrapdoor(), copperDoor(),
                    copperDoor().above(), copperDoor().below(), copperDoor().north(), copperTrapdoor(), torch()));
            for (BlockPos pos : fixture) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                    throw new IllegalStateException("fixture includes unloaded position " + pos);
                if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null
                        || network.data.nodes.containsKey(pos.asLong()) || network.data.terminals.containsKey(pos.asLong()))
                    throw new IllegalStateException("fixture position occupied/stale: " + pos + " = " + level.getBlockState(pos));
                originals.put(pos.immutable(), level.getBlockState(pos));
            }
            fixtureWritten = true;
            level.setBlock(lodestone(), Blocks.LODESTONE.defaultBlockState(), 3);
            level.setBlock(heart(y), Content.MECHANISM_HEART.defaultBlockState(), 3);
            level.setBlock(grate(y), Blocks.COPPER_GRATE.weathering().unaffected().defaultBlockState(), 3);
            level.setBlock(copper(y), Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState(), 3);
            level.setBlock(lamp(), Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
            level.setBlock(ironTrapdoor(), Blocks.IRON_TRAPDOOR.defaultBlockState(), 3);
            level.setBlock(copperTrapdoor(), Blocks.COPPER_TRAPDOOR.weathering().unaffected().defaultBlockState(), 3);
            level.setBlock(copperDoor().below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(copperDoor(), Blocks.COPPER_DOOR.weathering().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER), 3);
            level.setBlock(copperDoor().above(), Blocks.COPPER_DOOR.weathering().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), 3);
            level.setBlock(torch(), Blocks.REDSTONE_TORCH.defaultBlockState(), 3);
            for (int i = 0; i < 12; i++) network.tick();
            pulseStart = level.getGameTime();
            System.out.println("GV2_COPPER_SIGNAL fixture ready at " + heart(y));
        }

        private void require(boolean ok, String check) { if (!ok) throw new AssertionError(check); }
        private void fail(String message) { failures.add(message); System.err.println("GV2_COPPER_SIGNAL_FAIL " + message); }

        private void finish() {
            if (done) return;
            done = true;
            if (fixtureWritten) for (var entry : originals.entrySet()) {
                try {
                    BlockPos pos = entry.getKey();
                    if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null)
                        level.setBlock(pos, entry.getValue(), 3);
                } catch (Throwable error) { fail("restore " + entry.getKey() + ": " + error); }
            }
            try {
                if (network != null) for (int i = 0; i < 12; i++) network.tick();
            } catch (Throwable error) { fail("network cleanup: " + error); }
            try {
                long key = new ChunkPos(CHUNK_X, CHUNK_Z).pack();
                if (!wasForced && level.getForceLoadedChunks().contains(key)) level.setChunkForced(CHUNK_X, CHUNK_Z, false);
            } catch (Throwable error) { fail("force-load cleanup: " + error); }
            JsonObject report = new JsonObject();
            report.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            report.add("pulseVoltages", new Gson().toJsonTree(pulseVoltages));
            report.add("failures", new Gson().toJsonTree(failures));
            try { Files.writeString(RESULT, report.toString()); }
            catch (Exception error) { fail("write result: " + error); }
            System.out.println("GV2_COPPER_SIGNAL " + report);
        }

        private BlockPos heart() { return heart(level.getMaxY() - 8); }
        private BlockPos heart(int y) { return new BlockPos(X, y, Z); }
        private BlockPos grate(int y) { return heart(y).east(); }
        private BlockPos copper(int y) { return heart(y).east(2); }
        private BlockPos copper() { return heart().east(2); }
        private BlockPos lodestone() { return heart().west(); }
        private BlockPos lamp() { return copper().east(); }
        private BlockPos ironTrapdoor() { return copper().south(); }
        private BlockPos copperDoor() { return copper().north().below(); }
        private BlockPos copperTrapdoor() { return grate(level.getMaxY() - 8).south(); }
        private BlockPos torch() { return copper().above(); }
    }
}
