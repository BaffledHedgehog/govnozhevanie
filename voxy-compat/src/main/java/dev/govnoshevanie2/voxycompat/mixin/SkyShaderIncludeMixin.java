package dev.govnoshevanie2.voxycompat.mixin;

import com.google.common.collect.ImmutableMap;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import dev.govnoshevanie2.voxycompat.SkyOpaqueBridge;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import java.io.IOException;

@Mixin(ShaderManager.class)
abstract class SkyShaderIncludeMixin {
    @Redirect(method="loadInclude",at=@At(value="INVOKE",target="Lnet/minecraft/server/packs/resources/Resource;readAllAsString()Ljava/lang/String;"))
    private static String gv2$enable(Resource resource,Identifier id,Resource original,ImmutableMap.Builder<Identifier,ShaderSource.CachedIncludeSource> includes)throws IOException {
        return SkyOpaqueBridge.include(id)?SkyOpaqueBridge.ENABLED_INCLUDE:resource.readAllAsString();
    }
}
