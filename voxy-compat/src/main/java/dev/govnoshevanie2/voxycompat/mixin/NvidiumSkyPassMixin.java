package dev.govnoshevanie2.voxycompat.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import dev.govnoshevanie2.voxycompat.SkyMainPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Nvidium's terrain hook casts this argument to FrontendRenderPass. */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.util.SodiumChunkSection",remap=false)
abstract class NvidiumSkyPassMixin {
    @ModifyVariable(method="renderGroup",at=@At("HEAD"),argsOnly=true,ordinal=0,remap=false)
    private RenderPass gv2$nativeTerrainPass(RenderPass pass){
        return pass instanceof SkyMainPass sky?sky.terrainPass():pass;
    }
}
