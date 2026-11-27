package dev.govnoshevanie2.clientprobe.mixin;

import dev.govnoshevanie2.MechanicsClientProbe;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Captures the packet state consumed by vanilla's block destruction renderer. */
@Mixin(ClientPacketListener.class)
public abstract class MechanicsClientPacketMixin {
    @Inject(method = "handleBlockDestruction", at = @At("RETURN"))
    private void gv2$recordNativeCrack(ClientboundBlockDestructionPacket packet, CallbackInfo ci) {
        MechanicsClientProbe.recordCrack(packet);
    }
}
