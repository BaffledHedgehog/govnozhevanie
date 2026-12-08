package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Disposable fixture for validating native lodestone piston animation with a vanilla client. */
public final class PistonMotionFixture implements ModInitializer {
    private static final boolean LODESTONE_INTERACTION = Boolean.getBoolean("gv2.pistonInteractionProbe");
    private static final net.minecraft.world.level.block.Block TEST_BLOCK = LODESTONE_INTERACTION ? Blocks.LODESTONE
            : Boolean.getBoolean("gv2.pistonBlockEntity") ? Blocks.FURNACE : Boolean.getBoolean("gv2.pistonCompact")
            ? Content.MINER_CORE : Blocks.LODESTONE;
    private static final String PLAYER_NAME = "GV2RenderTest";
    private static final int CHUNK_X = -38, CHUNK_Z = 30;
    private static final BlockPos PISTON = new BlockPos(-601, 317, 485);
    private static final BlockPos SUPPORT = PISTON.below();
    private static final BlockPos SOURCE = PISTON.relative(Direction.EAST);
    private static final BlockPos DESTINATION = SOURCE.relative(Direction.EAST);
    private static final BlockPos POWER = PISTON.relative(Direction.NORTH);
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private ServerLevel level;
    private MinecraftServer server;
    private long chunkKey;
    private boolean wasForced;
    private boolean fixtureWritten;
    private boolean done;
    private int ticks;
    private int phase;
    private int settleTicks;
    private boolean sawExtension;
    private boolean sawRetraction;
    private ServerPlayer player;
    private boolean oldFlying;
    private ServerLevel oldLevel;
    private net.minecraft.world.phys.Vec3 oldPosition;
    private float oldYaw, oldPitch;
    private GameType oldGameType;
    private net.minecraft.world.item.ItemStack oldMainHand;
    private int oldSelectedSlot;
    private int clientWarmup;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            level = started.overworld();
            chunkKey = new ChunkPos(CHUNK_X, CHUNK_Z).pack();
            wasForced = level.getForceLoadedChunks().contains(chunkKey);
            if (!wasForced) level.setChunkForced(CHUNK_X, CHUNK_Z, true);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerPlayConnectionEvents.DISCONNECT.register((handler, ignored) -> {
                if (handler.player.getGameProfile().name().equals(PLAYER_NAME)) server.execute(this::cleanup);
            });
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> { if (stopping == server) cleanup(); });
            System.out.println("GV2_PISTON_MOTION_FIXTURE waiting_for=" + PLAYER_NAME);
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        if (++ticks > 2400) { System.err.println("GV2_PISTON_MOTION_FIXTURE timeout"); cleanup(); return; }
        if (!fixtureWritten) {
            if (player == null) {
                player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
                if (player == null) return;
                oldPosition = player.position();
                oldYaw = player.getYRot();
                oldPitch = player.getXRot();
                oldGameType = player.gameMode.getGameModeForPlayer();
                oldFlying = player.getAbilities().flying;
                oldLevel = player.level();
                oldSelectedSlot = player.getInventory().getSelectedSlot();
                oldMainHand = player.getMainHandItem().copy();
                player.setGameMode(GameType.CREATIVE);
                if (LODESTONE_INTERACTION) player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LODESTONE));
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                if (LODESTONE_INTERACTION)
                    player.teleportTo(level, -596.5, 318.0, 487.5, java.util.Set.of(), 125.0F, 26.0F, false);
                else player.teleportTo(level, -600.5, 318.0, 481.5, java.util.Set.of(), -8.0F, 30.0F, false);
                System.out.println("GV2_PISTON_MOTION_FIXTURE client_teleported; warming_chunk_and_resource_pack");
            }
            if (level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z) == null || ++clientWarmup < 100) return;
            try { setup(); }
            catch (Throwable failure) { System.err.println("GV2_PISTON_MOTION_FIXTURE setup_failed=" + failure); cleanup(); }
            return;
        }

        if (phase == 0) {
            if (++settleTicks >= 40) {
                set(POWER, Blocks.REDSTONE_BLOCK.defaultBlockState());
                phase = 1;
                settleTicks = 0;
                System.out.println("GV2_PISTON_MOTION_FIXTURE extension_started");
            }
            return;
        }
        PistonMovingBlockEntity moving = movingEntity();
        if (moving != null) {
            if (phase == 1) sawExtension = true;
            if (phase == 3) sawRetraction = true;
        }
        if (phase == 1 && sawExtension && moving == null && level.getBlockState(DESTINATION).is(TEST_BLOCK)) {
            if (++settleTicks >= 8) {
                set(POWER, Blocks.AIR.defaultBlockState());
                phase = 3;
                settleTicks = 0;
                System.out.println("GV2_PISTON_MOTION_FIXTURE retraction_started");
            }
        } else if (phase == 3 && sawRetraction && moving == null && level.getBlockState(SOURCE).is(TEST_BLOCK)) {
            if (++settleTicks >= 100) {
                System.out.println("GV2_PISTON_MOTION_FIXTURE complete extension=" + sawExtension
                        + " retraction=" + sawRetraction);
                cleanup();
            }
        }
    }

    private void setup() {
        List<BlockPos> positions = new ArrayList<>(List.of(PISTON, SUPPORT, SOURCE, DESTINATION, POWER));
        if (LODESTONE_INTERACTION) {
            positions.add(SOURCE.relative(Direction.NORTH));
            positions.add(DESTINATION.relative(Direction.NORTH));
        }
        for (BlockPos pos : positions) {
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                throw new IllegalStateException("fixture position is unloaded: " + pos);
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() || level.getBlockEntity(pos) != null)
                throw new IllegalStateException("fixture cell is occupied: " + pos + " = " + state);
            originals.put(pos.immutable(), state);
        }
        fixtureWritten = true;
        set(SUPPORT, Blocks.STONE.defaultBlockState());
        set(PISTON, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        set(SOURCE, TEST_BLOCK.defaultBlockState());
        if (LODESTONE_INTERACTION) {
            set(SOURCE.relative(Direction.NORTH), Blocks.STONE.defaultBlockState());
            set(DESTINATION.relative(Direction.NORTH), Blocks.STONE.defaultBlockState());
        }
        phase = 0;
        settleTicks = 0;
        System.out.println("GV2_PISTON_MOTION_FIXTURE geometry_prepared piston=" + PISTON
                + " source=" + SOURCE + " destination=" + DESTINATION);
    }

    private PistonMovingBlockEntity movingEntity() {
        for (BlockPos pos : List.of(SOURCE, DESTINATION)) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity instanceof PistonMovingBlockEntity moving && moving.getMovedState().is(TEST_BLOCK)) return moving;
        }
        return null;
    }

    private void set(BlockPos pos, BlockState state) { level.setBlock(pos, state, 3); }

    private void cleanup() {
        if (done || level == null) return;
        done = true;
        try {
            if (player != null && player.isAlive() && oldPosition != null) {
                player.teleportTo(oldLevel, oldPosition.x, oldPosition.y, oldPosition.z,
                        java.util.Set.of(), oldYaw, oldPitch, false);
                if (oldGameType != null) player.setGameMode(oldGameType);
                if (oldMainHand != null) player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, oldMainHand);
                player.getInventory().setSelectedSlot(oldSelectedSlot);
                player.getAbilities().flying = oldFlying;
                player.onUpdateAbilities();
            }
            if (fixtureWritten) for (var entry : originals.entrySet()) {
                BlockPos pos = entry.getKey();
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    level.setBlock(pos, entry.getValue(), 3);
                }
            }
            fixtureWritten = false;
        } catch (Throwable failure) {
            System.err.println("GV2_PISTON_MOTION_FIXTURE cleanup_failed=" + failure);
        } finally {
            if (!wasForced && level.getForceLoadedChunks().contains(chunkKey))
                level.setChunkForced(CHUNK_X, CHUNK_Z, false);
            System.out.println("GV2_PISTON_MOTION_FIXTURE cleaned");
        }
    }
}
