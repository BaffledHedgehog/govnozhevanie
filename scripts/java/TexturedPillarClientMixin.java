package dev.govnoshevanie2.pillarsync.mixin;

import dev.govnoshevanie2.TexturedPillarClientProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class TexturedPillarClientMixin {
    @Inject(method = "handleSoundEvent", at = @At("HEAD"))
    private void gv2$recordSoundPacket(ClientboundSoundPacket packet, CallbackInfo callback) {
        TexturedPillarClientProbe.recordServerSoundPacket(packet.getSound().value().location().toString(),
                packet.getX(), packet.getY(), packet.getZ());
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"))
    private void gv2$recordPlacementUpdate(ClientboundBlockUpdatePacket packet, CallbackInfo callback) {
        var pos = packet.getPos();
        TexturedPillarClientProbe.recordBlockUpdate(pos, packet.getBlockState().isAir());
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void gv2$recordCorrection(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread() && mc.player != null) {
            var position = packet.change().position();
            TexturedPillarClientProbe.recordCorrection(packet.id(), position.x, position.y, position.z);
        }
    }
}
