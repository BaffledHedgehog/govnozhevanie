package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.probe.OrdinarySkyFrameCapture;
import dev.govnoshevanie2.probe.RawSkyFrameCapture;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=GameRenderer.class,priority=1100)
abstract class SkySceneAlphaCaptureMixin {
    @Inject(method="applyPostEffects",at=@At("HEAD"))
    private void gv2$captureRawScene(CallbackInfo ci){
        String name=OrdinarySkyFrameCapture.sceneCaptureName();
        if(name!=null)RawSkyFrameCapture.capture(((GameRenderer)(Object)this).mainRenderTarget().getColorTexture(),name+"-scene-rgba");
    }
}
