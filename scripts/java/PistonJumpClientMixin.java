package dev.govnoshevanie2.pistonjump.mixin;

import dev.govnoshevanie2.PistonJumpClientProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Captures server position corrections only while the probe marks a movement stage active. */
@Mixin(ClientPacketListener.class)
abstract class PistonJumpClientMixin {
    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void gv2$recordPositionCorrection(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.isSameThread() && minecraft.player != null) {
            var position = packet.change().position();
            PistonJumpClientProbe.recordCorrection(packet.id(), position.x, position.y, position.z);
        }
    }
}
