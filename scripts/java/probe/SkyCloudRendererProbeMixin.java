package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.probe.SkyCloudProbeState;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Samples the renderer entry after call-site wrappers, independently of the compatibility addon. */
@Mixin(CloudRenderer.class)
public abstract class SkyCloudRendererProbeMixin {
    @Mixin(Display.TextDisplay.class)
    public interface GlyphText {
        @Invoker("getText") Component gv2$rawText();
    }
    @Inject(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("HEAD"))
    private void gv2$nativeCloudArguments(int color, CloudStatus status, float height, int range,
                                         Vec3 camera, long gameTime, float partialTick, CallbackInfo ci) {
        SkyCloudProbeState.prepared(color, status, height, range, camera, gameTime, partialTick);
    }

    @Mixin(LevelRenderer.class)
    public static abstract class Extracted {
        @Shadow @Final private LevelRenderState levelRenderState;
        @Shadow @Final private OptionsRenderState optionsRenderState;
        @Inject(method = "prepareTranslucents", at = @At("HEAD"))
        private void gv2$extractedCloudArguments(CallbackInfo ci) {
            SkyCloudProbeState.extracted(levelRenderState, optionsRenderState);
        }
    }

    @Mixin(GameRenderer.class)
    public static abstract class Frame {
        @Inject(method = "applyPostEffects", at = @At("HEAD"))
        private void gv2$cloudCaptureFrame(CallbackInfo ci) { SkyCloudProbeState.capture(); }
    }
}
