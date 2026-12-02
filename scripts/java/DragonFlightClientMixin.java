package dev.govnoshevanie2.dragonflight.mixin;

import dev.govnoshevanie2.DragonFlightClientProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes vanilla HUD and authoritative movement packets for the isolated flight client. */
@Mixin(ClientPacketListener.class)
abstract class DragonFlightClientMixin {
    @Inject(method = "handleParticleEvent", at = @At("TAIL"))
    private void gv2$recordExhaust(net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket packet, CallbackInfo callback) {
        if (Minecraft.getInstance().isSameThread()) DragonFlightClientProbe.recordExhaust(packet);
    }

    @Inject(method = "setActionBarText", at = @At("TAIL"))
    private void gv2$recordActionBar(ClientboundSetActionBarTextPacket packet, CallbackInfo callback) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.isSameThread()) DragonFlightClientProbe.recordActionBar(packet.text());
    }

    @Inject(method = "handleSystemChat", at = @At("TAIL"))
    private void gv2$recordOverlayChat(ClientboundSystemChatPacket packet, CallbackInfo callback) {
        if (packet.overlay()) DragonFlightClientProbe.recordActionBar(packet.content());
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void gv2$recordCorrection(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread() || minecraft.player == null) return;
        var position = packet.change().position();
        DragonFlightClientProbe.recordCorrection(packet.id(), position.x, position.y, position.z);
    }
}
