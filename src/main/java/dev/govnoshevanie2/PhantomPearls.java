package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import eu.pb4.polymer.core.api.utils.PolymerSyncedObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.util.Prediction;

import java.util.ArrayList;
import java.util.IdentityHashMap;

/** Pair successful main-hand throws with Q in the same server tick, in either packet order. */
public final class PhantomPearls {
    private static final IdentityHashMap<ServerPlayer, Action> ACTIONS = new IdentityHashMap<>();
    private static final class Action {
        final long tick;
        final int slot;
        ItemStack pendingStack;
        ItemStack usedStack;
        boolean pendingAll, used, paired;
        Action(ServerPlayer player) {
            tick = player.level().getGameTime();
            slot = player.getInventory().getSelectedSlot();
        }
    }
    private PhantomPearls() {}

    public static void initialize() {
        // Preserve the vanilla registry entry: registerOverlay hides its ID from vanilla clients.
        PolymerSyncedObject.setPlainSyncedObject(BuiltInRegistries.ITEM, Items.ENDER_PEARL, new PolymerItem() {
            @Override public net.minecraft.world.item.Item getPolymerItem(ItemStack stack, PacketContext context) {
                return Items.ENDER_PEARL;
            }

            @Override public void modifyBasePolymerItemStack(ItemStack client, ItemStack original,
                    PacketContext context, HolderLookup.Provider registries) {
                appendPearlLore(client);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (ACTIONS.isEmpty()) return;
            for (var entry : ACTIONS.entrySet()) flush(entry.getKey(), entry.getValue());
            ACTIONS.clear();
        });
    }

    /** Native player removal runs on the server thread, before its inventory is saved. */
    public static void disconnected(ServerPlayer player) {
        var action = ACTIONS.remove(player);
        if (action != null) flush(player, action);
    }

    /** Replaces the optimistic creative-slot echo after vanilla accepts a raw creative stack. */
    public static void syncCreativePearl(ServerPlayer player, int slot) {
        if (slot < 0 || slot >= player.inventoryMenu.slots.size()) return;
        var menuSlot = player.inventoryMenu.getSlot(slot);
        if (menuSlot.container != player.getInventory()) return;
        var stack = menuSlot.getItem();
        if (!stack.is(Items.ENDER_PEARL)) return;
        var clientStack = stack.copy();
        appendPearlLore(clientStack);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket(
                menuSlot.getContainerSlot(), clientStack));
    }

    private static void appendPearlLore(ItemStack client) {
        var lore = new ArrayList<>(client.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        var hint = Content.description("item.minecraft.ender_pearl.description");
        if (lore.contains(hint)) return;
        lore.add(hint);
        client.set(DataComponents.LORE, new ItemLore(lore));
    }

    /** Called at the native drop invocation, after vanilla packet checks. */
    public static void drop(ServerPlayer player, boolean all) {
        var stack = player.getMainHandItem();
        var action = ACTIONS.get(player);
        if (action != null && (action.tick != player.level().getGameTime()
                || action.slot != player.getInventory().getSelectedSlot())) {
            flush(player, action);
            ACTIONS.remove(player);
            action = null;
        }
        if (action != null && action.used && !action.paired && (stack == action.usedStack
                || (stack.isEmpty() && action.usedStack.isEmpty()))) {
            emit(player, action);
            if (all && stack.is(Items.ENDER_PEARL)) player.drop(true);
            return;
        }
        if (!stack.is(Items.ENDER_PEARL)) { player.drop(all); return; }
        if (action != null && action.pendingStack != null) flush(player, action);
        action = new Action(player);
        action.pendingStack = stack;
        action.pendingAll = all;
        ACTIONS.put(player, action);
    }

    public static void used(ServerPlayer player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return;
        var action = ACTIONS.get(player);
        if (action == null || action.tick != player.level().getGameTime()
                || action.slot != player.getInventory().getSelectedSlot()
                || (action.pendingStack != null && action.pendingStack != player.getMainHandItem())) {
            if (action != null) flush(player, action);
            action = new Action(player);
            ACTIONS.put(player, action);
        }
        action.used = true;
        action.usedStack = player.getMainHandItem();
        if (action.pendingStack != null && !action.paired) {
            boolean all = action.pendingAll;
            action.pendingStack = null;
            emit(player, action);
            if (all && player.getMainHandItem().is(Items.ENDER_PEARL)) player.drop(true);
        }
    }

    private static void emit(ServerPlayer player, Action action) {
        action.paired = true;
        player.drop(new ItemStack(Content.PHANTOM_ENDER_PEARL), true, Prediction.SERVER_ONLY);
        player.containerMenu.broadcastChanges();
    }

    private static void flush(ServerPlayer player, Action action) {
        if (action.pendingStack == null) return;
        var pending = action.pendingStack;
        action.pendingStack = null;
        if (player.getInventory().getItem(action.slot) != pending || pending.isEmpty()) {
            player.containerMenu.broadcastChanges();
            return;
        }
        int selected = player.getInventory().getSelectedSlot();
        player.getInventory().setSelectedSlot(action.slot);
        try { player.drop(action.pendingAll); }
        finally { player.getInventory().setSelectedSlot(selected); }
    }
}
