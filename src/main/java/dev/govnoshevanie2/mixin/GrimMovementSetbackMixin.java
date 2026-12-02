package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Prevents Grim movement checks from cancelling or correcting vanilla movement. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.manager.SetbackTeleportUtil", remap = false)
abstract class GrimMovementSetbackMixin {
    @Inject(method = {"executeForceResync()V", "executeNonSimulatingForceResync()V",
            "executeNonSimulatingSetback()V"},
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipMovementCorrection(CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "sendSetback(Lac/grim/grimac/utils/data/SetBackData;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipMovementSetback(@Coerce Object data, CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "executeViolationSetback()Z", at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipViolationCorrection(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }

    @Inject(method = "shouldBlockMovement()Z", at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$allowMovement(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}
