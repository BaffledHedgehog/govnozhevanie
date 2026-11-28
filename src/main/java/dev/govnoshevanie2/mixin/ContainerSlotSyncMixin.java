package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ContainerClickSyncContext;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.RemoteSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps optimistic client click images aligned with vanilla's hashed remote-slot cache. */
@Mixin(AbstractContainerMenu.class)
abstract class ContainerSlotSyncMixin implements ContainerClickSyncContext {
    @Unique private ServerPlayer govnoshevanie2$clickPlayer;
    @Unique private ServerboundContainerClickPacket govnoshevanie2$click;

    @Override
    public void govnoshevanie2$publishClick(ServerPlayer player, ServerboundContainerClickPacket packet,
            Runnable broadcast) {
        var previousPlayer = govnoshevanie2$clickPlayer;
        var previousClick = govnoshevanie2$click;
        govnoshevanie2$clickPlayer = player;
        govnoshevanie2$click = packet;
        try {
            broadcast.run();
        } finally {
            govnoshevanie2$clickPlayer = previousPlayer;
            govnoshevanie2$click = previousClick;
        }
    }

    @WrapOperation(method = "synchronizeSlotToRemote", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/RemoteSlot;matches(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean govnoshevanie2$confirmPredictedSlot(RemoteSlot remote, ItemStack current,
            Operation<Boolean> original, @Local(argsOnly = true) int index) {
        boolean matches = original.call(remote, current);
        if (matches && govnoshevanie2$click != null
                && govnoshevanie2$click.changedSlots().containsKey(index)) {
            var menu = (AbstractContainerMenu) (Object) this;
            govnoshevanie2$clickPlayer.connection.send(new ClientboundContainerSetSlotPacket(
                    menu.containerId, menu.getStateId(), index, current.copy()));
        }
        return matches;
    }

    @WrapOperation(method = "synchronizeCarriedToRemote", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/RemoteSlot;matches(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean govnoshevanie2$confirmPredictedCursor(RemoteSlot remote, ItemStack current,
            Operation<Boolean> original) {
        boolean matches = original.call(remote, current);
        if (matches && govnoshevanie2$click != null
                && (govnoshevanie2$click.containerInput() != ContainerInput.QUICK_CRAFT
                || AbstractContainerMenu.getQuickcraftHeader(govnoshevanie2$click.buttonNum()) == 2)) {
            govnoshevanie2$clickPlayer.connection.send(new ClientboundSetCursorItemPacket(current.copy()));
        }
        return matches;
    }

    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "synchronizeSlotToRemote", index = 2,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/ContainerSynchronizer;sendSlotChange(Lnet/minecraft/world/inventory/AbstractContainerMenu;ILnet/minecraft/world/item/ItemStack;)V"))
    private ItemStack govnoshevanie2$sendCurrentSlotImage(ItemStack outgoing,
            @Local(argsOnly = true) ItemStack current) {
        // Inventory callbacks can mutate current after the memoized packet image was captured.
        return ItemStack.matches(outgoing, current) ? outgoing : current.copy();
    }
}
