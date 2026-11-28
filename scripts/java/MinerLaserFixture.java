package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.List;

/** Disposable client-render fixture; run only in the isolated development world. */
public final class MinerLaserFixture implements ModInitializer {
    private static final BlockPos CORE = new BlockPos(-600, 308, 484);
    private static final BlockPos FIRST = new BlockPos(-602, 303, 485);
    private static final BlockPos SECOND = new BlockPos(-598, 303, 485);
    private static final BlockPos BLOCKER = new BlockPos(-600, 306, 480);
    private final LinkedHashMap<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel level, previousLevel;
    private ServerPlayer player;
    private Vec3 previousPosition;
    private GameType previousMode;
    private float previousYaw, previousPitch;
    private boolean previousFlying, forcedBefore, setup, done;
    private int ticks, warmup, workTicks;
    private MechanismMiner.State miner;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            level = server.overworld();
            forcedBefore = level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(-38, 30));
            if (!forcedBefore) level.setChunkForced(-38, 30, true);
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(ignored -> cleanup());
        ServerPlayConnectionEvents.DISCONNECT.register((handler, ignored) -> {
            if (handler.player == player) server.execute(this::cleanup);
        });
    }

    private void tick(MinecraftServer ticking) {
        if (done || server != ticking || level == null) return;
        if (++ticks > 6000) { System.err.println("GV2_MINER_LASER_FIXTURE timeout"); cleanup(); return; }
        try {
            if (player == null) {
                player = server.getPlayerList().getPlayerByName("GV2LaserTest");
                if (player == null) return;
                previousLevel = player.level(); previousPosition = player.position();
                previousYaw = player.getYRot(); previousPitch = player.getXRot();
                previousMode = player.gameMode.getGameModeForPlayer(); previousFlying = player.getAbilities().flying;
                player.setGameMode(GameType.CREATIVE);
                player.getAbilities().flying = true; player.onUpdateAbilities();
                player.teleportTo(level, -600, 305, 478, java.util.Set.of(), 0, 0, false);
            }
            if (++warmup < 100 || level.getChunkSource().getChunkNow(-38, 30) == null) return;
            if (!setup) {
                for (int x = CORE.getX() - 3; x <= CORE.getX() + 3; x++)
                    for (int z = CORE.getZ() - 3; z <= CORE.getZ() + 3; z++)
                        for (int y = 303; y <= 308; y++)
                            if (!level.getBlockState(new BlockPos(x, y, z)).isAir())
                                throw new IllegalStateException("laser fixture is occupied");
                if (!level.getBlockState(BLOCKER).isAir())
                    throw new IllegalStateException("laser fixture blocker position is occupied");
                for (var pos : List.of(CORE, FIRST, SECOND, BLOCKER)) originals.put(pos, level.getBlockState(pos));
                level.setBlock(CORE, Content.MINER_CORE.defaultBlockState(), 3);
                level.setBlock(FIRST, Blocks.OBSIDIAN.defaultBlockState(), 3);
                level.setBlock(SECOND, Blocks.OBSIDIAN.defaultBlockState(), 3);
                // The near block hides the middle of the beam while leaving its upper and lower ends visible.
                level.setBlock(BLOCKER, Blocks.OBSIDIAN.defaultBlockState(), 3);
                int cursor = (CORE.getY() - 1 - FIRST.getY()) * 49
                        + (FIRST.getZ() - CORE.getZ() + 3) * 7 + FIRST.getX() - CORE.getX() + 3;
                miner = new MechanismMiner.State(cursor, -1, 0, java.util.Optional.empty(), java.util.Optional.empty());
                setup = true;
                System.out.println("GV2_MINER_LASER_FIXTURE geometry_ready");
                return;
            }
            if (warmup < 140) return;
            if (++workTicks > 360) { cleanup(); return; }
            MechanismMiner.work(level, CORE, miner, List.of());
        } catch (Throwable error) {
            error.printStackTrace(); System.err.println("GV2_MINER_LASER_FIXTURE failed=" + error); cleanup();
        }
    }

    private void cleanup() {
        if (done || level == null) return;
        done = true;
        if (miner != null) miner.stopLaser();
        for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        if (setup) {
            for (var entity : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(CORE).inflate(8))) entity.discard();
        }
        if (player != null && previousPosition != null) {
            boolean online = server.getPlayerList().getPlayer(player.getUUID()) == player;
            if (online) player.teleportTo(previousLevel, previousPosition.x, previousPosition.y, previousPosition.z,
                    java.util.Set.of(), previousYaw, previousPitch, false);
            player.setGameMode(previousMode); player.getAbilities().flying = previousFlying; player.onUpdateAbilities();
        }
        if (!forcedBefore) level.setChunkForced(-38, 30, false);
        System.out.println("GV2_MINER_LASER_FIXTURE cleaned");
    }
}
