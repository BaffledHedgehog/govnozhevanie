package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Disposable powered-lamp hall for a real vanilla-client light-packet capture. */
public final class ElectricLampVisualFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2RenderTest";
    private static final Path WORK = Path.of(System.getProperty("gv2.lampVisualWork"));
    private static final BlockPos LAMP = new BlockPos(8, 252, 1);
    private static final BlockPos HEART = new BlockPos(8, 251, 1);
    private static final BlockPos COPPER = new BlockPos(7, 251, 1);
    private static final BlockPos ROD = new BlockPos(6, 251, 1);
    private static final BlockPos EDIT = new BlockPos(32, 252, 4);
    private static final BlockPos FAR = new BlockPos(56, 252, 4);
    private static final int FIRST_CHUNK_X = 0, LAST_CHUNK_X = 5, CHUNK_Z = 0;

    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<Long> newlyForced = new ArrayList<>();
    private ServerLevel level;
    private MinecraftServer server;
    private ServerPlayer player;
    private Vec3 oldPosition;
    private ServerLevel oldLevel;
    private float oldYaw, oldPitch;
    private GameType oldGameType;
    private boolean oldFlying;
    private boolean worldChanged;
    private boolean cleaned;
    private boolean cleanupSucceeded;
    private boolean done;
    private int ticks;
    private int warmTicks;
    private int editedTicks;
    private int offTicks;
    private String phase = "waiting";
    private int stage;
    private CopperData.Pulse fixturePulse;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            level = started.overworld();
            try {
                Files.createDirectories(WORK);
                Files.deleteIfExists(WORK.resolve("command.txt"));
                Files.deleteIfExists(WORK.resolve("result.json"));
                Files.deleteIfExists(WORK.resolve("result.json.tmp"));
                Files.deleteIfExists(WORK.resolve("server-result.json"));
                Files.deleteIfExists(WORK.resolve("phase.json"));
                setPhase("waiting");
                for (int x = FIRST_CHUNK_X; x <= LAST_CHUNK_X; x++) {
                    long key = new ChunkPos(x, CHUNK_Z).pack();
                    if (!level.getForceLoadedChunks().contains(key)) {
                        newlyForced.add(key);
                        level.setChunkForced(x, CHUNK_Z, true);
                    }
                    level.getChunk(x, CHUNK_Z);
                }
                System.out.println("GV2_LAMP_VISUAL waiting_for=" + PLAYER_NAME);
            } catch (Throwable failure) {
                fail(failure);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
            if (stopping == server) {
                if (!done) fail(new IllegalStateException("server stopped before client result"));
                cleanup();
            }
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        if (++ticks > 2400) { fail(new IllegalStateException("fixture timeout at stage " + stage)); return; }
        try {
            if (stage == 0) {
                if (player == null) player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
                if (player == null || !allChunksLoaded() || ++warmTicks < 10) return;
                setupHall();
                rememberPlayer();
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(level, 16.5, 252, 4.5, Set.of(), -90.0F, 0.0F, false);
                stage = 1;
                return;
            }
            if (stage == 1) {
                var component = CopperNetworks.get(level).members.get(LAMP.asLong());
                if (component == null || component.dirty || component.hearts == 0) return;
                if (fixturePulse == null) {
                    fixturePulse = new CopperData.Pulse(HEART.asLong(), level.getGameTime() + 5000, 1000);
                    var network = CopperNetworks.get(level); network.data.pulses.add(fixturePulse);
                    component.pulses.add(fixturePulse); network.active.add(component); network.data.setDirty();
                }
                if (!player.getGameProfile().name().equals(PLAYER_NAME)) return;
                if (level.getBlockState(LAMP).getValue(BlockStateProperties.POWERED)
                        && ElectricLamps.extended(level, FAR) == 149) {
                    // FAR is Manhattan distance 51 from the 200-level source; the detached field is 149.
                    setPhase("on");
                    stage = 2;
                    System.out.println("GV2_LAMP_VISUAL phase=on");
                }
                return;
            }
            if (stage == 2 && consumeCommand("edit")) {
                put(EDIT, Blocks.STONE.defaultBlockState());
                stage = 3;
                return;
            }
            if (stage == 3) {
                if (++editedTicks < 5 || ElectricLamps.extended(level, EDIT) != 0
                        || !ElectricLamps.state(level).notices.isEmpty()) return;
                setPhase("edited");
                stage = 4;
                System.out.println("GV2_LAMP_VISUAL phase=edited");
                return;
            }
            if (stage == 4 && consumeCommand("off")) {
                clearPower();
                put(ROD, level.getBlockState(ROD).setValue(BlockStateProperties.POWERED, false));
                stage = 5;
                return;
            }
            if (stage == 5) {
                if (++offTicks < 5 || level.getBlockState(LAMP).getValue(BlockStateProperties.POWERED)
                        || ElectricLamps.extended(level, FAR) != 0
                        || !ElectricLamps.state(level).notices.isEmpty()) return;
                setPhase("off");
                stage = 6;
                System.out.println("GV2_LAMP_VISUAL phase=off");
                return;
            }
            if (stage == 6 && Files.exists(WORK.resolve("result.json"))) {
                boolean clientPassed = JsonParser.parseString(Files.readString(WORK.resolve("result.json")))
                        .getAsJsonObject().get("passed").getAsBoolean();
                if (!clientPassed) { fail(new IllegalStateException("client visual checks failed")); return; }
                int offLight = ElectricLamps.extended(level, FAR);
                boolean lampOff = !level.getBlockState(LAMP).getValue(BlockStateProperties.POWERED);
                done = true;
                cleanup();
                boolean chunksRestored = newlyForced.stream().noneMatch(level.getForceLoadedChunks()::contains);
                var report = new LinkedHashMap<String, Object>();
                report.put("passed", cleanupSucceeded && chunksRestored && lampOff && offLight == 0);
                report.put("lamp_powered_off", lampOff);
                report.put("source_off_extended_light", offLight);
                report.put("edited_block", EDIT.toShortString());
                report.put("far_block", FAR.toShortString());
                report.put("forced_chunks_restored", chunksRestored);
                report.put("world_restored", cleanupSucceeded);
                Files.writeString(WORK.resolve("server-result.json"),
                        new GsonBuilder().setPrettyPrinting().create().toJson(report));
            }
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    private void clearPower() {
        if (fixturePulse == null || level == null) return;
        var network = CopperNetworks.get(level); network.data.pulses.remove(fixturePulse);
        var component = network.members.get(HEART.asLong());
        if (component != null) { component.pulses.remove(fixturePulse); network.active.add(component); }
        network.data.setDirty(); fixturePulse = null;
    }

    private void setupHall() {
        ArrayList<BlockPos> geometry = new ArrayList<>(2200);
        for (int x = 0; x <= 80; x++) for (int z = 0; z <= 9; z++) {
            geometry.add(new BlockPos(x, 250, z));
            geometry.add(new BlockPos(x, 254, z));
        }
        for (int x = 0; x <= 80; x++) for (int y = 251; y <= 253; y++) {
            geometry.add(new BlockPos(x, y, 0));
            geometry.add(new BlockPos(x, y, 9));
        }
        for (int y = 251; y <= 253; y++) for (int z = 0; z <= 9; z++) {
            geometry.add(new BlockPos(0, y, z));
            geometry.add(new BlockPos(80, y, z));
        }
        geometry.add(LAMP); geometry.add(HEART); geometry.add(COPPER); geometry.add(ROD); geometry.add(EDIT);
        for (BlockPos pos : geometry) {
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                throw new IllegalStateException("fixture chunk is not loaded: " + pos);
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new IllegalStateException("fixture cell is occupied: " + pos);
            originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        }
        worldChanged = true;
        for (int x = 0; x <= 80; x++) for (int z = 0; z <= 9; z++) {
            put(new BlockPos(x, 250, z), Blocks.STONE.defaultBlockState());
            put(new BlockPos(x, 254, z), Blocks.STONE.defaultBlockState());
        }
        for (int x = 0; x <= 80; x++) for (int y = 251; y <= 253; y++) {
            put(new BlockPos(x, y, 0), Blocks.STONE.defaultBlockState());
            put(new BlockPos(x, y, 9), Blocks.STONE.defaultBlockState());
        }
        for (int y = 251; y <= 253; y++) for (int z = 0; z <= 9; z++) {
            put(new BlockPos(0, y, z), Blocks.STONE.defaultBlockState());
            put(new BlockPos(80, y, z), Blocks.STONE.defaultBlockState());
        }
        put(LAMP, Content.ELECTRIC_LAMP.defaultBlockState());
        put(HEART, Content.MECHANISM_HEART.defaultBlockState());
        put(COPPER, Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState());
        put(ROD, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.WEST)
                .setValue(BlockStateProperties.POWERED, true));
        put(EDIT, Blocks.AIR.defaultBlockState());
        System.out.println("GV2_LAMP_VISUAL hall_prepared");
    }

    private void rememberPlayer() {
        oldPosition = player.position();
        oldLevel = player.level();
        oldYaw = player.getYRot();
        oldPitch = player.getXRot();
        oldGameType = player.gameMode.getGameModeForPlayer();
        oldFlying = player.getAbilities().flying;
    }

    private boolean allChunksLoaded() {
        for (int x = FIRST_CHUNK_X; x <= LAST_CHUNK_X; x++)
            if (level.getChunkSource().getChunkNow(x, CHUNK_Z) == null) return false;
        return true;
    }

    private boolean consumeCommand(String expected) throws Exception {
        Path command = WORK.resolve("command.txt");
        if (!Files.exists(command)) return false;
        String value = Files.readString(command).trim();
        if (!expected.equals(value)) return false;
        Files.deleteIfExists(command);
        return true;
    }

    private void put(BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }

    private void setPhase(String value) throws Exception {
        phase = value;
        Files.writeString(WORK.resolve("phase.json"), new GsonBuilder().create().toJson(Map.of("phase", value)));
    }

    private void fail(Throwable failure) {
        if (done) return;
        done = true;
        System.err.println("GV2_LAMP_VISUAL failed=" + failure);
        try {
            setPhase("failed");
            Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("passed", false, "error", failure.toString(), "stage", stage)));
        } catch (Exception writeFailure) { failure.addSuppressed(writeFailure); }
        cleanup();
    }

    private void cleanup() {
        if (cleaned) return;
        cleaned = true;
        boolean restored = true;
        try {
            clearPower();
            if (player != null && player.isAlive() && oldPosition != null) {
                player.teleportTo(oldLevel, oldPosition.x, oldPosition.y, oldPosition.z,
                        Set.of(), oldYaw, oldPitch, false);
                if (oldGameType != null) player.setGameMode(oldGameType);
                player.getAbilities().flying = oldFlying;
                player.onUpdateAbilities();
            }
            if (worldChanged) for (var entry : originals.entrySet()) {
                BlockPos pos = entry.getKey();
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null)
                    level.setBlock(pos, entry.getValue(), Block.UPDATE_ALL);
            }
            worldChanged = false;
        } catch (Throwable failure) {
            restored = false;
            System.err.println("GV2_LAMP_VISUAL cleanup_failed=" + failure);
        } finally {
            for (long key : newlyForced) level.setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), false);
            System.out.println("GV2_LAMP_VISUAL cleaned");
        }
        cleanupSucceeded = restored;
    }
}
