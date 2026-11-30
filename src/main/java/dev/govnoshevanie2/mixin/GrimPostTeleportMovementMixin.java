package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Allow a real jump to be the first position packet after a teleport or piston resync. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.predictionengine.MovementCheckRunner", remap = false)
abstract class GrimPostTeleportMovementMixin {
    @ModifyExpressionValue(method = "check", at = @At(value = "INVOKE",
            target = "Lac/grim/grimac/utils/data/SetBackData;getTicksComplete()I"), remap = false)
    private int govnoshevanie2$allowFirstMovement(int completed) {
        // Stationary clients need not send a position packet before jumping. Skip the
        // one-packet jump/knockback resync gate; normal prediction and Simulation still run.
        // This changes only the query, never the saved teleport state or its acknowledgement.
        return completed == 1 ? 2 : completed;
    }
}
