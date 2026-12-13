package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.probe.BrainsGuiFrameCapture;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes the complete framebuffer after world, GUI, and HUD rendering. */
@Mixin(GameRenderer.class)
abstract class BrainsGuiFrameMixin {
    @Inject(method = "render", at = @At("RETURN"))
    private void gv2$captureFullGuiFrame(CallbackInfo ci) {
        BrainsGuiFrameCapture.capture((GameRenderer) (Object) this);
    }
}
