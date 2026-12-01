package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.UseRemainder;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.util.Prediction;

import java.util.ArrayList;
import java.util.IdentityHashMap;

/** Pair successful main-hand throws with Q; compensate the client's empty-hand prediction for the last pearl. */
public final class PhantomPearls {
    private static final String PREDICTED_REMAINDER = "gv2_predicted_pearl_remainder";
    private static final long BASE_PAIR_TICKS = 6;
    private static final long MAX_PAIR_TICKS = 40;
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
        VanillaItemHints.register(Items.ENDER_PEARL, PhantomPearls::preparePearlClientStack,
                "item.minecraft.ender_pearl.description");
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

    private static void preparePearlClientStack(ItemStack client, ItemStack original) {
        // Make a single predicted use stay visually equipped. This is only added to
        // Polymer's client copy; the authoritative server stack never gets the component.
        client.remove(DataComponents.USE_REMAINDER);
        boolean remainder = original.getOrDefault(DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY).copyTag().getBooleanOr(PREDICTED_REMAINDER, false);
        if (client.getCount() == 1 && !remainder) {
            // Polymer also transforms nested templates. Mark that plain leaf so its
            // encoder does not recursively attach another USE_REMAINDER forever.
            var leaf = new ItemStack(Items.ENDER_PEARL);
            net.minecraft.world.item.component.CustomData.update(DataComponents.CUSTOM_DATA,
                    leaf, tag -> tag.putBoolean(PREDICTED_REMAINDER, true));
            client.set(DataComponents.USE_REMAINDER,
                    new UseRemainder(ItemStackTemplate.fromNonEmptyStack(leaf)));
        }
        var lore = new ArrayList<>(client.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        lore.removeIf(line -> line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                && text.getKey().equals("item.minecraft.ender_pearl.description.2"));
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
        // Vanilla may predict the last slot as empty, while stack drops can arrive after
        // use packets on a different tick. Reconcile the authoritative slot in both cases.
        action.expires = action.tick + pairWindow(player);
        syncSelectedSlot(player, action);
    }

    private static boolean current(ServerPlayer player, Action action) {
        long now = player.level().getGameTime();
        return action.level == player.level() && action.slot == player.getInventory().getSelectedSlot()
                && now >= action.tick && now <= action.expires;
    }

    private static long pairWindow(ServerPlayer player) {
        // Vanilla reports a smoothed RTT: the first reply contributes only a quarter
        // of the real delay. Allow that initial response plus both compensation legs.
        // Before the first sample, use one second rather than treating unknown ping as zero.
        long latency = player.connection.latency();
        long roundTrip = latency <= 0 ? 1000 : Math.min(2000L, latency * 4L);
        return Math.clamp(BASE_PAIR_TICKS + (roundTrip + 49L) / 50L,
                BASE_PAIR_TICKS, MAX_PAIR_TICKS);
    }

    private static void syncSelectedSlot(ServerPlayer player, Action action) {
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket(
                action.slot, player.getInventory().getItem(action.slot).copy()));
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket(
                net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND,
                player.getOffhandItem().copy()));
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
        action.expires = player.level().getGameTime() + pairWindow(player);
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
        syncSelectedSlot(player, action);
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
        // The earlier direct compensation packet bypassed the menu's prediction cache.
        // Explicitly reconcile the deferred ordinary Q as well as a successful pair.
        syncSelectedSlot(player, action);
        player.containerMenu.broadcastChanges();
    }
}
