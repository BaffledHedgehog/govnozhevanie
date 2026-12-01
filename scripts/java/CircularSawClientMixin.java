package dev.govnoshevanie2.sawprobe.mixin;

import dev.govnoshevanie2.CircularSawClientProbe;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class CircularSawClientMixin {
    @Inject(method = "handleBlockDestruction", at = @At("TAIL"))
    private void gv2$crack(ClientboundBlockDestructionPacket packet, CallbackInfo ci) {
        CircularSawClientProbe.crack(packet.getPos(), packet.getProgress());
    }
}
