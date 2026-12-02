package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Disables Grim's movement velocity bookkeeping; vanilla knockback and explosion packets still pass through. */
@Pseudo
@Mixin(targets = {
        "ac.grim.grimac.checks.impl.velocity.KnockbackHandler",
        "ac.grim.grimac.checks.impl.velocity.ExplosionHandler"
}, remap = false)
abstract class GrimVelocityChecksMixin {
    @Inject(method = "onPacketSend(Lcom/github/retrooper/packetevents/event/PacketSendEvent;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipVelocityCheck(@Coerce Object event, CallbackInfo ci) { ci.cancel(); }
}
