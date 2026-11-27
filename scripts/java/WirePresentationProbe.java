package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Dev-only short-lived fixture for a real protocol connection, without a player-facing command. */
public final class WirePresentationProbe implements ModInitializer {
    private static final int SPYGLASS_SLOT = 8, SUSPENSION_SLOT = 1, PEARL_SLOT = 0;
    private Creeper creeper;
    private WarningSphere warning;
    private net.minecraft.server.level.ServerPlayer fixturePlayer;
    private ItemStack savedSpyglassSlot = ItemStack.EMPTY, savedSuspensionSlot = ItemStack.EMPTY, savedPearlSlot = ItemStack.EMPTY;
    private int savedSelectedSlot;
    private int age;
    private boolean complete, loadoutSaved, spyglassStarted;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var player = server.getPlayerList().getPlayerByName("GV2ProtoTest");
            if (player == null) { if (fixturePlayer != null) cleanup(fixturePlayer); else clearWorld(); return; }
            if (complete) return;
            age++;
            if (age == 40) {
                saveLoadout(player);
                var data = new net.minecraft.nbt.CompoundTag(); ResonantCreeper.prepareSummon(data);
                data.putBoolean("Invulnerable", true);
                creeper = new Creeper(net.minecraft.world.entity.EntityTypes.CREEPER, player.level());
                creeper.load(net.minecraft.world.level.storage.TagValueInput.create(
                        net.minecraft.util.ProblemReporter.DISCARDING, player.level().registryAccess(), data));
                creeper.setPos(player.position().add(3, 0, 0));
                creeper.setNoAi(true);
                player.level().addFreshEntity(creeper);
                warning = new WarningSphere(player.level(), player.position().add(0, 3, 4));

                player.getInventory().setItem(SUSPENSION_SLOT, new ItemStack(Content.DRILLING_SUSPENSION));
                player.getInventory().setItem(PEARL_SLOT, new ItemStack(Items.ENDER_PEARL));
                player.inventoryMenu.broadcastChanges();
                PhantomPearls.syncCreativePearl(player, 36);
                player.level().playSound(null, player.getX(), player.getY(), player.getZ(), Content.SUSPENSION_USE,
                        net.minecraft.sounds.SoundSource.PLAYERS, 1.0F, 1.0F);
                System.out.println("GV2_WIRE_PRESENTATION_STARTED");
            }
            if (age == 45) startSpyglass(player);
            if (age == 65) stopSpyglass(player);
            if (warning != null && warning.tick()) { warning.close(); warning = null; }
            if (age >= 150) { cleanup(player); complete = true; }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> server.execute(() -> {
            if (handler.player == fixturePlayer) cleanup(handler.player);
        }));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (fixturePlayer != null) cleanup(fixturePlayer); else clearWorld();
        });
    }

    private void saveLoadout(net.minecraft.server.level.ServerPlayer player) {
        fixturePlayer = player;
        savedSelectedSlot = player.getInventory().getSelectedSlot();
        savedSpyglassSlot = player.getInventory().getItem(SPYGLASS_SLOT).copy();
        savedSuspensionSlot = player.getInventory().getItem(SUSPENSION_SLOT).copy();
        savedPearlSlot = player.getInventory().getItem(PEARL_SLOT).copy();
        loadoutSaved = true;
    }

    private void startSpyglass(net.minecraft.server.level.ServerPlayer player) {
        player.getInventory().setItem(SPYGLASS_SLOT, new ItemStack(Content.REACTING_SPYGLASS));
        player.getInventory().setSelectedSlot(SPYGLASS_SLOT);
        player.connection.send(new ClientboundSetHeldSlotPacket(SPYGLASS_SLOT));
        player.inventoryMenu.broadcastChanges();
        Content.REACTING_SPYGLASS.use(player.level(), player, InteractionHand.MAIN_HAND);
        boolean zoom = player.getPostEffects().contains(Govnoshevanie2.id("scope_zoom"));
        spyglassStarted = player.isUsingItem() && player.getUseItem().is(Content.REACTING_SPYGLASS) && zoom;
        System.out.println("GV2_WIRE_SPYGLASS_STARTED using=" + player.isUsingItem() + " zoom=" + zoom);
        System.out.println("GV2_WIRE_SPYGLASS_ASSERT_STARTED ok=" + spyglassStarted);
    }

    private void stopSpyglass(net.minecraft.server.level.ServerPlayer player) {
        if (player.isUsingItem()) player.releaseUsingItem();
        boolean zoom = player.getPostEffects().contains(Govnoshevanie2.id("scope_zoom"));
        boolean stopped = !player.isUsingItem() && !zoom;
        System.out.println("GV2_WIRE_SPYGLASS_STOPPED started=" + spyglassStarted + " stopped=" + stopped + " zoom=" + zoom);
        System.out.println("GV2_WIRE_SPYGLASS_ASSERT_STOPPED ok=" + (spyglassStarted && stopped));
        restoreSlot(player, SPYGLASS_SLOT, savedSpyglassSlot);
        player.getInventory().setSelectedSlot(savedSelectedSlot);
        player.connection.send(new ClientboundSetHeldSlotPacket(savedSelectedSlot));
        player.inventoryMenu.broadcastChanges();
    }

    private void cleanup(net.minecraft.server.level.ServerPlayer player) {
        if (player.isUsingItem() && player.getUseItem().is(Content.REACTING_SPYGLASS)) player.stopUsingItem();
        TelescopeVision.stop(player, true);
        if (loadoutSaved) {
            restoreSlot(player, SPYGLASS_SLOT, savedSpyglassSlot);
            restoreSlot(player, SUSPENSION_SLOT, savedSuspensionSlot);
            restoreSlot(player, PEARL_SLOT, savedPearlSlot);
            player.getInventory().setSelectedSlot(savedSelectedSlot);
            player.connection.send(new ClientboundSetHeldSlotPacket(savedSelectedSlot));
            player.inventoryMenu.broadcastChanges();
            loadoutSaved = false;
        }
        clearWorld();
        fixturePlayer = null;
    }

    private static void restoreSlot(net.minecraft.server.level.ServerPlayer player, int slot, ItemStack stack) {
        player.getInventory().setItem(slot, stack.copy());
    }

    private void clearWorld() {
        if (warning != null) { warning.close(); warning = null; }
        if (creeper != null) { creeper.discard(); creeper = null; System.out.println("GV2_WIRE_PRESENTATION_CLEANED"); }
    }
}
