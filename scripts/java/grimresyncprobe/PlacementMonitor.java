package dev.govnoshevanie2.grimresync;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Probe-only landing pad, inventory grant, and confirmation of real client placements. */
public final class PlacementMonitor implements ModInitializer {
    private static final int X = 128, FLOOR_Y = 99, Z = 128;
    private static final Map<ServerLevel, Map<BlockPos, BlockState>> ORIGINALS = new IdentityHashMap<>();
    private static UUID target;
    private static ItemStack originalSlot = ItemStack.EMPTY;
    private static int originalSelected;
    private static BlockPos pendingPlacement;
    private static BlockState pendingBefore;
    private static ServerLevel pendingLevel;
    private static String pendingDimension;
    private static int pendingTicks;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (target != null) return;
            ServerPlayer player = handler.player;
            target = player.getUUID();
            originalSelected = player.getInventory().getSelectedSlot();
            originalSlot = player.getInventory().getItem(0).copy();
            player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 32));
            player.getInventory().setSelectedSlot(0);
            player.containerMenu.broadcastChanges();
            System.out.println("GV2_GRIM_PLACEMENT_MONITOR_READY player=" + player.getGameProfile().name());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (!handler.player.getUUID().equals(target)) return;
            server.execute(() -> restoreInventory(handler.player));
        });
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register(this::afterChangeLevel);
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (target == null || !player.getUUID().equals(target) || pendingDimension == null) return InteractionResult.PASS;
            System.out.println("GV2_GRIM_USE_BLOCK dimension=" + world.dimension().identifier()
                    + " held=" + player.getItemInHand(hand) + " hit=" + hit.getBlockPos());
            BlockPos placed = hit.getBlockPos().relative(hit.getDirection());
            pendingLevel = (ServerLevel) world;
            pendingPlacement = placed.immutable();
            pendingBefore = world.getBlockState(placed);
            pendingTicks = 0;
            return InteractionResult.PASS;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> observePlacement());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> restorePads());
        System.out.println("GV2_GRIM_PLACEMENT_MONITOR_LOADED");
    }

    private void afterChangeLevel(ServerPlayer player, ServerLevel origin, ServerLevel destination) {
        if (target == null || !player.getUUID().equals(target)) return;
        var saved = ORIGINALS.computeIfAbsent(destination, level -> new LinkedHashMap<>());
        for (int x = X - 2; x <= X + 2; x++) {
            for (int z = Z - 2; z <= Z + 2; z++) {
                for (int y = FLOOR_Y; y <= FLOOR_Y + 3; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    saved.putIfAbsent(pos, destination.getBlockState(pos));
                    destination.setBlock(pos, y == FLOOR_Y
                            ? Blocks.STONE.defaultBlockState()
                            : Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 32));
        player.getInventory().setSelectedSlot(0);
        player.inventoryMenu.broadcastChanges();
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(0));
        pendingDimension = destination.dimension().identifier().toString();
        pendingLevel = null;
        pendingPlacement = null;
        pendingBefore = null;
        System.out.println("GV2_GRIM_PLACEMENT_EXPECTED dimension=" + pendingDimension
                + " from=" + origin.dimension().identifier());
    }

    private void observePlacement() {
        if (pendingPlacement == null || pendingLevel == null) return;
        BlockState now = pendingLevel.getBlockState(pendingPlacement);
        if (!now.isAir() && !now.equals(pendingBefore)) {
            System.out.println("GV2_GRIM_CLIENT_BLOCK_CONFIRMED dimension=" + pendingDimension
                    + " pos=" + pendingPlacement + " block=" + now);
            pendingDimension = null;
            pendingPlacement = null;
            pendingBefore = null;
            pendingLevel = null;
            return;
        }
        if (++pendingTicks > 40) {
            System.out.println("GV2_GRIM_CLIENT_BLOCK_NOT_CONFIRMED dimension=" + pendingDimension
                    + " pos=" + pendingPlacement);
            pendingPlacement = null;
            pendingBefore = null;
            pendingLevel = null;
        }
    }

    private static void restoreInventory(ServerPlayer player) {
        if (target == null || !player.getUUID().equals(target)) return;
        player.getInventory().setItem(0, originalSlot);
        player.getInventory().setSelectedSlot(originalSelected);
        player.containerMenu.broadcastChanges();
        target = null;
        pendingDimension = null;
        System.out.println("GV2_GRIM_PLACEMENT_MONITOR_RELEASED player=" + player.getGameProfile().name());
    }

    private static void restorePads() {
        for (var entry : ORIGINALS.entrySet()) {
            ServerLevel level = entry.getKey();
            for (var block : entry.getValue().entrySet()) level.setBlock(block.getKey(), block.getValue(), 3);
        }
        ORIGINALS.clear();
    }
}
