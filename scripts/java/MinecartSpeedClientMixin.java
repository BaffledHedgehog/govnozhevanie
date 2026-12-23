package dev.govnoshevanie2.minecartprobe.mixin;

import dev.govnoshevanie2.MinecartSpeedClientProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class MinecartSpeedClientMixin {
    @Inject(method = "handleForgetLevelChunk", at = @At("TAIL"))
    private void gv2$observeChunkUnload(net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) MinecartSpeedClientProbe.observeChunkUnload();
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void govnoshevanie2$recordMinecartCorrection(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.isSameThread() && minecraft.player != null)
            MinecartSpeedClientProbe.recordCorrection(packet.id(), packet.change().position());
    }
}
