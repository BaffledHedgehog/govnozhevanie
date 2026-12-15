package dev.govnoshevanie2.voxycompat.mixin;

import dev.govnoshevanie2.voxycompat.VoxyCompatResources;
import org.lwjgl.opengl.GL30C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Uses the secondary fragment output as the blend factor for exact sky tags. */
@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.NormalRenderPipeline", remap = false)
abstract class VoxyBlendStateMixin {
    @Unique private boolean govnoshevanie2$dualSourceAvailable;
    private static final int GL_SRC_ALPHA = 0x0302;
    private static final int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    private static final int GL_ONE = 1;
    private static final int GL_SRC1_ALPHA = 0x8589;
    private static final int GL_ONE_MINUS_SRC1_ALPHA = 0x88FB;

    @Inject(method = "<init>(Lme/cortex/voxy/client/core/RenderProperties;Lme/cortex/voxy/client/core/rendering/hierachical/AsyncNodeManager;Lme/cortex/voxy/client/core/rendering/hierachical/NodeCleaner;Lme/cortex/voxy/client/core/rendering/hierachical/HierarchicalOcclusionTraverser;Ljava/util/function/BooleanSupplier;)V",
            at = @At("TAIL"), remap = false)
    private void govnoshevanie2$capturePipelineBuild(@Coerce Object properties,
                                                      @Coerce Object nodeManager,
                                                      @Coerce Object nodeCleaner,
                                                      @Coerce Object traversal,
                                                      @Coerce Object workSupplier,
                                                      CallbackInfo callback) {
        govnoshevanie2$dualSourceAvailable = VoxyCompatResources.consumeFinalBlitPatch();
        VoxyCompatResources.reportPipelineBlendMode(govnoshevanie2$dualSourceAvailable);
    }

    @Redirect(
            method = "finish(Lme/cortex/voxy/client/core/rendering/Viewport;IIII)V",
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL30C;glBlendFuncSeparate(IIII)V",
                    remap = false),
            remap = false)
    private void govnoshevanie2$preserveSceneMarkers(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        if (govnoshevanie2$dualSourceAvailable
                && srcRgb == GL_SRC_ALPHA && dstRgb == GL_ONE_MINUS_SRC_ALPHA
                && srcAlpha == GL_ONE && dstAlpha == GL_ONE_MINUS_SRC_ALPHA) {
            GL30C.glBlendFuncSeparate(GL_SRC1_ALPHA, GL_ONE_MINUS_SRC1_ALPHA,
                    GL_ONE, GL_ONE_MINUS_SRC1_ALPHA);
        } else {
            GL30C.glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
        }
    }

    @Inject(method = "finish(Lme/cortex/voxy/client/core/rendering/Viewport;IIII)V",
            at = @At("RETURN"), remap = false)
    private void govnoshevanie2$restoreNativeBlendFactors(@Coerce Object viewport,
                                                          int x, int y, int width, int height,
                                                          CallbackInfo callback) {
        if (govnoshevanie2$dualSourceAvailable) {
            GL30C.glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA,
                    GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        }
    }
}
