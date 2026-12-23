package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.probe.SkyRainProbeState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Uses the native rain texture/geometry/blending; freezes only its animation inputs. */
@Mixin(WeatherEffectRenderer.class)
public abstract class SkyRainRendererProbeMixin {
    @ModifyVariable(method="extractRenderState", at=@At("HEAD"), argsOnly=true, ordinal=0)
    private float gv2$rainPartialTick(float value) { return SkyRainProbeState.ENABLED ? 0 : value; }
    @ModifyArg(method="extractRenderState", at=@At(value="INVOKE", target=
            "Lnet/minecraft/client/renderer/WeatherEffectRenderer;createRainColumnInstance(Lnet/minecraft/util/RandomSource;JIIIIIF)Lnet/minecraft/client/renderer/WeatherEffectRenderer$ColumnInstance;"), index=1)
    private long gv2$rainClock(long value) { return SkyRainProbeState.ENABLED ? SkyRainProbeState.clock() : value; }
    @Inject(method="extractRenderState", at=@At("RETURN"))
    private void gv2$rainGeometry(ClientLevel level, float partialTick, Vec3 camera, WeatherRenderState state, CallbackInfo ci) {
        SkyRainProbeState.extracted(level, state);
    }
    @Mixin(GameRenderer.class)
    public static abstract class Frame {
        @Inject(method="applyPostEffects", at=@At("HEAD"))
        private void gv2$rainCapture(CallbackInfo ci) { SkyRainProbeState.capture(); }
    }
}
