package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.probe.OrdinarySkyFrameCapture;

import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class OrdinarySkyRenderCaptureMixin {
    @Inject(method = "applyPostEffects", at = @At("HEAD"))
    private void gv2$captureMainBeforePostEffects(CallbackInfo ci) {
        OrdinarySkyFrameCapture.capture((GameRenderer) (Object) this, false);
    }

    @Inject(method = "applyPostEffects", at = @At("RETURN"))
    private void gv2$captureMainAfterPostEffects(CallbackInfo ci) {
        OrdinarySkyFrameCapture.capture((GameRenderer) (Object) this, true);
    }
}
