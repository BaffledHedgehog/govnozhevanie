package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.probe.SkyBlockClientState;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRenderer.class)
public abstract class SkyBlockEndReferenceMixin {
    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void gv2$nativeEndReference(ClientLevel level, float partialTick, Camera camera,
                                       SkyRenderState state, CallbackInfo info) {
        if (SkyBlockClientState.nativeEndReference) {
            state.skybox = DimensionType.Skybox.END;
            state.endFlashIntensity = 0;
        }
    }
}
