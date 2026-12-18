package dev.govnoshevanie2.voxycompat.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.govnoshevanie2.voxycompat.SkyOpaqueBridge;
import dev.govnoshevanie2.voxycompat.SkyCloudSettings;
import net.minecraft.client.renderer.PostPass;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(PostPass.class)
abstract class SkyPostPassMixin {
    @Shadow @Final private RenderPipeline pipeline;
    @Redirect(method="lambda$addToFrame$1",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/systems/RenderSystem;bindDefaultUniforms(Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
    private void gv2$bindSkyOpaque(RenderPass pass){
        RenderSystem.bindDefaultUniforms(pass);
        if(SkyOpaqueBridge.POST.equals(pipeline.getShaders().get(ShaderType.FRAGMENT))){
            pass.setUniform("SkyOpaqueSampler",SkyOpaqueBridge.view(),RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            SkyCloudSettings.bind(pass);
        }
    }
}
