package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PistonMotion;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Restore lodestone mover presentation after ordinary client-predicted block interaction updates. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class PistonInteractionResyncMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handlePlayerAction", at = @At("RETURN"))
    private void gv2$resyncLodestoneAfterAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        PistonMotion.afterPlayerBlockInteraction(player, packet.getPos());
    }

    @Inject(method = "handleUseItemOn", at = @At("RETURN"))
    private void gv2$resyncLodestoneAfterPlacement(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        PistonMotion.afterPlayerBlockInteraction(player, packet.hitResult().getBlockPos());
    }
}
