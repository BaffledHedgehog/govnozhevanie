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

/** Pair successful main-hand throws with Q; compensate the client's empty-hand prediction for the last pearl. */
public final class PhantomPearls {
    private static final IdentityHashMap<ServerPlayer, Action> ACTIONS = new IdentityHashMap<>();
    private static final class Action {
        final long tick;
        final int slot;
        final net.minecraft.server.level.ServerLevel level;
        long expires;
        ItemStack pendingStack;
        ItemStack usedStack;
        boolean pendingAll, used, paired;
        Action(ServerPlayer player) {
            tick = player.level().getGameTime();
            slot = player.getInventory().getSelectedSlot();
            level = player.level();
            expires = tick;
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
            var iterator = ACTIONS.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                var player = entry.getKey(); var action = entry.getValue();
                if (player.isRemoved() || !current(player, action) || player.level().getGameTime() >= action.expires) {
                    iterator.remove();
                    flush(player, action);
                }
            }
        });
    }

    /** Native player removal runs on the server thread, before its inventory is saved. */
    public static void disconnected(ServerPlayer player) {
        var action = ACTIONS.remove(player);
        if (action != null) flush(player, action);
    }

    private static void appendPearlLore(ItemStack client) {
        var lore = new ArrayList<>(client.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        lore.removeIf(line -> line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                && text.getKey().equals("item.minecraft.ender_pearl.description.2"));
        var hint = Content.description("item.minecraft.ender_pearl.description");
        if (!lore.contains(hint)) lore.add(hint);
        client.set(DataComponents.LORE, new ItemLore(lore));
    }

    /** Called at the native drop invocation, after vanilla packet checks. */
    public static void drop(ServerPlayer player, boolean all) {
        var stack = player.getMainHandItem();
        var action = ACTIONS.get(player);
        if (action != null && !current(player, action)) {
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
        if (action != null && action.pendingStack != null) {
            ACTIONS.remove(player);
            flush(player, action);
            stack = player.getMainHandItem();
        }
        if (!stack.is(Items.ENDER_PEARL)) { player.drop(all); return; }
        action = new Action(player);
        action.pendingStack = stack;
        action.pendingAll = all;
        ACTIONS.put(player, action);
        if (stack.getCount() == 1) {
            // Vanilla processes Q before use and sends no air-use packet from an empty hand.
            // Echo the real slot, then allow the held use key's four-tick retry plus one round trip.
            action.expires += Math.clamp(6L + (Math.max(0, player.connection.latency()) + 49L) / 50, 6, 20);
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket(
                    action.slot, stack.copy()));
        }
    }

    private static boolean current(ServerPlayer player, Action action) {
        long now = player.level().getGameTime();
        return action.level == player.level() && action.slot == player.getInventory().getSelectedSlot()
                && now >= action.tick && now <= action.expires;
    }

    public static void used(ServerPlayer player, InteractionHand hand, ItemStack thrownStack) {
        if (hand != InteractionHand.MAIN_HAND) return;
        var action = ACTIONS.get(player);
        if (action == null || !current(player, action)
                || (action.pendingStack != null && action.pendingStack != thrownStack)) {
            if (action != null) flush(player, action);
            action = new Action(player);
            ACTIONS.put(player, action);
        }
        action.used = true;
        action.usedStack = thrownStack;
        action.expires = player.level().getGameTime();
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
