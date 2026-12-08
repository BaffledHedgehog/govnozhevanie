package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.SurveillanceCameras;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lazily clears revoked cards from a storage menu when a player accesses it. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class TrackingCardAccessMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleContainerClick", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V", shift = At.Shift.AFTER))
    private void gv2PruneRevokedCards(ServerboundContainerClickPacket packet, CallbackInfo callback) {
        SurveillanceCameras.pruneMenu(player.containerMenu, player.level().getServer());
    }
}
