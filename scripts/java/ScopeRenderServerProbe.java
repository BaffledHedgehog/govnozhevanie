package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/** Temporary guarded scene for an actual game client, not a player-facing test command. */
public final class ScopeRenderServerProbe implements ModInitializer {
    private final Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
    private final Map<Long, Boolean> forced = new LinkedHashMap<>();
    private ServerLevel level;
    private ServerPlayer player;
    private int ticks;
    private boolean ready, done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            for (int z = 29; z <= 30; z++) {
                long key = net.minecraft.world.level.ChunkPos.pack(-38, z);
                forced.put(key, level.getForceLoadedChunks().contains(key));
                level.setChunkForced(-38, z, true);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null) return;
            if (++ticks > 3600) { cleanup(); return; }
            if (ready) return;
            var connected = server.getPlayerList().getPlayerByName("GV2RenderTest");
            if (connected == null || !connected.isAlive()) return;
            player = connected;
            if (level.getChunkSource().getChunkNow(-38, 29) == null
                    || level.getChunkSource().getChunkNow(-38, 30) == null) return;
            try {
                var front = new BlockPos(-602, 251, 489);
                var rear = new BlockPos(-600, 251, 492);
                guard(front); guard(rear);
                for (int x = -601; x <= -599; x++) for (int z = 473; z <= 475; z++)
                    guard(new BlockPos(x, 249, z));
                for (int y = 250; y <= 253; y++) for (int x = -600; x <= -598; x++)
                    guard(new BlockPos(x, y, 491));
                level.setBlock(front, Content.ORE.defaultBlockState(), 3);
                level.setBlock(rear, Content.ORE.defaultBlockState(), 3);
                for (BlockPos pos : saved.keySet()) if (!pos.equals(front) && !pos.equals(rear))
                    level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                player.setGameMode(GameType.CREATIVE);
                player.setHealth(player.getMaxHealth());
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                player.teleportTo(level, -600.5, 250, 474.5, java.util.Set.of(), 0, 0, false);
                player.getInventory().setSelectedSlot(0);
                player.getInventory().setItem(0, new ItemStack(Content.REACTING_SPYGLASS));
                player.getInventory().setItem(1, new ItemStack(net.minecraft.world.item.Items.SPYGLASS));
                player.inventoryMenu.broadcastChanges();
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(0));
                ready = true;
                System.out.println("GV2_RENDER_SCENE_READY: front ore (-602,251,489), rear ore (-600,251,492), stone wall z=491");
            } catch (Throwable failure) {
                System.err.println("GV2_RENDER_SCENE_FAILURE " + failure);
                cleanup();
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> server.execute(() -> {
            if (handler.player == player) cleanup();
        }));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
    }
    private void guard(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.isAir()) throw new IllegalStateException("Render fixture is occupied: " + pos);
        saved.put(pos, state);
    }
    private void cleanup() {
        if (done || level == null) return;
        done = true;
        if (player != null) {
            player.releaseUsingItem();
            player.getInventory().clearContent();
            TelescopeVision.stop(player, false);
        }
        for (var entry : saved.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        for (var entry : forced.entrySet()) {
            var pos = net.minecraft.world.level.ChunkPos.unpack(entry.getKey());
            level.setChunkForced(pos.x(), pos.z(), entry.getValue());
        }
        System.out.println("GV2_RENDER_SCENE_CLEANED");
    }
}
