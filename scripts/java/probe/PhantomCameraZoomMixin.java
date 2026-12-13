package dev.govnoshevanie2.probe.mixin;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Test-only camera FOV override for zoom captures below the native option minimum. */
@Mixin(Camera.class)
abstract class PhantomCameraZoomMixin {
    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void gv2$overrideZoomFov(float tickDelta, CallbackInfoReturnable<Float> result) {
        String encoded = System.getProperty("gv2.phantomZoomFov");
        if (encoded == null) return;
        float fov;
        try { fov = Float.parseFloat(encoded); }
        catch (NumberFormatException ignored) { return; }
        if (!Float.isFinite(fov) || fov <= 0.0F) return;
        result.setReturnValue(fov);
        System.setProperty("gv2.phantomZoomFovHits",
                Integer.toString(Integer.getInteger("gv2.phantomZoomFovHits", 0) + 1));
    }
}
