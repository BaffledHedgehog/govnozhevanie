package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Bypasses prediction for ordinary movement packets, retaining Grim's server-teleport acknowledgement path. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.predictionengine.MovementCheckRunner", remap = false)
abstract class GrimMovementRunnerMixin {
    @Inject(method = "check(Lac/grim/grimac/utils/anticheat/update/PositionUpdate;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$skipPrediction(@Coerce Object update, CallbackInfo ci) {
        if (!((GrimPositionUpdateAccess) update).govnoshevanie2$isTeleport()) ci.cancel();
    }
}
