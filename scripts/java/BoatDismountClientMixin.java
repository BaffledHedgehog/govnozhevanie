package dev.govnoshevanie2.boatprobe.mixin;
import dev.govnoshevanie2.BoatDismountClientProbe;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class BoatDismountClientMixin {
    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void govnoshevanie2$recordBoatDismountCorrection(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        if (minecraft.isSameThread() && minecraft.player != null) {
            BoatDismountClientProbe.recordCorrection(packet.id(), packet.change().position());
        }
    }
}
