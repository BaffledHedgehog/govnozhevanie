package dev.govnoshevanie2.voxycompat.mixin;

import dev.govnoshevanie2.voxycompat.*;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=LevelRenderer.class,priority=500)
abstract class SkyLevelRendererMixin {
    @Shadow @Final private LevelRenderState levelRenderState;
    @Shadow @Final private OptionsRenderState optionsRenderState;

    // Capture the same extracted snapshot that vanilla passes to CloudRenderer.prepare,
    // including the OFF case in which vanilla skips prepare altogether.
    @Inject(method="prepareTranslucents",at=@At("HEAD"))
    private void gv2$cloudSettings(CallbackInfo ci){
        SkyCloudSettings.capture(levelRenderState,optionsRenderState);
    }

    @ModifyVariable(method="lambda$addMainPass$0",at=@At("STORE"),ordinal=0)
    private RenderPass gv2$wrapMain(RenderPass pass) {
        return SkyOpaqueBridge.active()?new SkyMainPass(pass,Minecraft.getInstance().gameRenderer.mainRenderTarget()):pass;
    }
    @Inject(method="executeSolid",at=@At("RETURN"))
    private void gv2$captureOpaque(ChunkSectionsToRender chunks,FeatureRenderDispatcher.PreparedFrame features,RenderPass pass,CallbackInfo ci){
        if(pass instanceof SkyMainPass sky)sky.finishOpaque();
    }
    @Inject(method="close",at=@At("HEAD"))
    private void gv2$release(CallbackInfo ci){SkyOpaqueBridge.close();}
    @Inject(method="endFrame",at=@At("TAIL"))
    private void gv2$finishCloudSettings(CallbackInfo ci){SkyCloudSettings.endFrame();}
}
