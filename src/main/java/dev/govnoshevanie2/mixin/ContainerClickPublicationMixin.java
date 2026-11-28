package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ContainerClickSyncContext;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Makes the accepted click available while vanilla publishes its authoritative menu state. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class ContainerClickPublicationMixin {
    @Shadow public ServerPlayer player;

    @WrapOperation(method = "handleContainerClick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;broadcastChanges()V"))
    private void govnoshevanie2$publishClick(AbstractContainerMenu menu, Operation<Void> original,
            ServerboundContainerClickPacket packet) {
        ((ContainerClickSyncContext) menu).govnoshevanie2$publishClick(player, packet, () -> original.call(menu));
    }
}
