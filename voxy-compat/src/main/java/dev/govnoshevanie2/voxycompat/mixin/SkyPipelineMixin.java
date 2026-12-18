package dev.govnoshevanie2.voxycompat.mixin;

import com.mojang.renderpearl.api.pipeline.*;
import dev.govnoshevanie2.voxycompat.SkyOpaqueBridge;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.*;

@Mixin(RenderPipeline.Builder.class)
abstract class SkyPipelineMixin {
    @Shadow @Final private Map<ShaderType,Identifier> shaders;
    @Shadow @Final private ColorTargetState[] colorTargetStates;
    @Shadow public abstract RenderPipeline.Builder withBindGroupLayout(BindGroupLayout layout);
    @Inject(method="build",at=@At("HEAD"))
    private void gv2$skyLayout(CallbackInfoReturnable<RenderPipeline> ci){
        if(SkyOpaqueBridge.POST.equals(shaders.get(ShaderType.FRAGMENT)))
            withBindGroupLayout(BindGroupLayout.builder()
                    .withUniform("SkyOpaqueSampler",UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("SkyCloudSettings",UniformType.UNIFORM_BUFFER).build());
        // Classic translucent pipelines in some renderers replace destination alpha.
        // Keep their RGB equation exactly; alpha must accumulate foreground coverage.
        for(int i=0;i<colorTargetStates.length;i++){
            var state=colorTargetStates[i];if(state==null||state.blendFunction().isEmpty())continue;
            var blend=state.blendFunction().get();
            if(blend.color().destFactor()==BlendFactor.ONE_MINUS_SRC_ALPHA&&blend.alpha().sourceFactor()==BlendFactor.ONE
                    &&blend.alpha().destFactor()==BlendFactor.ZERO)
                colorTargetStates[i]=new ColorTargetState(Optional.of(new BlendFunction(blend.color(),
                        new BlendEquation(BlendFactor.ONE,BlendFactor.ONE_MINUS_SRC_ALPHA,BlendOp.ADD))),state.format(),state.writeMask());
        }
    }
}
