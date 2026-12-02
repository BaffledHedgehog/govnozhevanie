package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Disables Grim's vehicle packet heuristics without suppressing ordinary packet checks. */
@Pseudo
@Mixin(targets = {
        "ac.grim.grimac.checks.impl.vehicle.VehicleA",
        "ac.grim.grimac.checks.impl.vehicle.VehicleB",
        "ac.grim.grimac.checks.impl.vehicle.VehicleE"
}, remap = false)
abstract class GrimVehiclePacketChecksMixin {
    @Inject(method = "onPreViaPacketReceive(Lcom/github/retrooper/packetevents/event/PacketReceiveEvent;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipVehiclePacketCheck(@Coerce Object event, CallbackInfo ci) { ci.cancel(); }
}
