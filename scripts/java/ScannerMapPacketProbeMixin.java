package dev.govnoshevanie2.scannerprobe.mixin;

import dev.govnoshevanie2.ScannerMapClientProbe;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes each applied client map patch before the next client tick can coalesce state. */
@Mixin(ClientPacketListener.class)
abstract class ScannerMapPacketProbeMixin {
    @Inject(method = "handleMapItemData", at = @At("TAIL"))
    private void gv2$recordMapPatch(ClientboundMapItemDataPacket packet, CallbackInfo ci) {
        ScannerMapClientProbe.recordMapPacket(packet);
    }
}
