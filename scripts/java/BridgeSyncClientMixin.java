package dev.govnoshevanie2.bridgesync.mixin;

import dev.govnoshevanie2.BridgeSyncClientProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class BridgeSyncClientMixin {
    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void gv2$recordCorrection(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.isSameThread() && minecraft.player != null) {
            var position = packet.change().position();
            BridgeSyncClientProbe.recordCorrection(packet.id(), position.x, position.y, position.z);
        }
    }
}
