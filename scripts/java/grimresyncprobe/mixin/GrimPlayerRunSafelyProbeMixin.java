package dev.govnoshevanie2.grimprobe.mixin;

import dev.govnoshevanie2.GrimResyncWorldFenceProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Holds the Runnable that actually reaches GrimPlayer after the production callsite wrapper. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.player.GrimPlayer", remap = false)
abstract class GrimPlayerRunSafelyProbeMixin {
    @Inject(method = "runSafely(Ljava/lang/Runnable;)V", at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$holdLateSend(Runnable task, CallbackInfo ci) {
        if (GrimResyncWorldFenceProbe.isTarget(this)
                && GrimResyncWorldFenceProbe.captureLateSend(task)) ci.cancel();
    }
}
