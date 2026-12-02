package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Disables Grim's movement prediction/check dispatch while leaving packet checks (including Reach) active. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.manager.CheckManager", remap = false)
abstract class GrimMovementDispatchMixin {
    @Inject(method = "onPrePredictionReceivePacket(Lcom/github/retrooper/packetevents/event/PacketReceiveEvent;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipMovementPacketChecks(@Coerce Object event, CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "onPositionUpdate(Lac/grim/grimac/utils/anticheat/update/PositionUpdate;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipPositionChecks(@Coerce Object update, CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "onRotationUpdate(Lac/grim/grimac/utils/anticheat/update/RotationUpdate;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipRotationChecks(@Coerce Object update, CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "onVehiclePositionUpdate(Lac/grim/grimac/utils/anticheat/update/VehiclePositionUpdate;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipVehicleChecks(@Coerce Object update, CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "onPredictionFinish(Lac/grim/grimac/utils/anticheat/update/PredictionComplete;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipPredictionChecks(@Coerce Object update, CallbackInfo ci) { ci.cancel(); }
}
