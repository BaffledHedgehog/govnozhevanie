package dev.govnoshevanie2.grimmovementprobe.mixin;

import dev.govnoshevanie2.GrimMovementClientProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes vanilla server position packets while the automated movement trial is active. */
@Mixin(ClientPacketListener.class)
abstract class GrimMovementClientMixin {
    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void gv2$recordPositionCorrection(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (client.isSameThread() && client.player != null)
            GrimMovementClientProbe.recordCorrection(packet.id(), packet.change().position());
    }
}
