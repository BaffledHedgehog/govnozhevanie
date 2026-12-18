package dev.govnoshevanie2.probe.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.govnoshevanie2.probe.OrdinarySkyFrameCapture;
import dev.govnoshevanie2.probe.RawSkyFrameCapture;
import dev.govnoshevanie2.voxycompat.SkyOpaqueBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=SkyOpaqueBridge.class,remap=false)
abstract class SkyOpaqueFrameCaptureMixin {
    @Unique private static String gv2$lastName;
    @Inject(method="capture",at=@At("TAIL"),remap=false)
    private static void gv2$captureBridge(RenderTarget main,CallbackInfo ci){
        String name=OrdinarySkyFrameCapture.bridgeCaptureName();
        if(name==null||name.equals(gv2$lastName))return;
        gv2$lastName=name;
        RawSkyFrameCapture.capture(main.getColorTexture(),name+"-mask");
        RawSkyFrameCapture.capture(SkyOpaqueBridge.view().texture(),name+"-opaque");
    }
}
