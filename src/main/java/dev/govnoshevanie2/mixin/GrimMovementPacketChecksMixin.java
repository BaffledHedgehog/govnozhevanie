package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stops movement-only checks registered on the general packet listeners; combat packet checks remain active. */
@Pseudo
@Mixin(targets = {
        "ac.grim.grimac.checks.impl.timer.NegativeTimer",
        "ac.grim.grimac.checks.impl.groundspoof.NoFall",
        "ac.grim.grimac.checks.impl.movement.SetbackBlocker",
        "ac.grim.grimac.checks.impl.vehicle.VehicleD",
        "ac.grim.grimac.checks.impl.vehicle.VehicleF"
}, remap = false)
abstract class GrimMovementPacketChecksMixin {
    @Inject(method = "onPacketReceive(Lcom/github/retrooper/packetevents/event/PacketReceiveEvent;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipMovementPacketCheck(@Coerce Object event, CallbackInfo ci) { ci.cancel(); }
}
