package dev.govnoshevanie2.voxycompat.mixin;

import dev.govnoshevanie2.voxycompat.SkyCloudSettings;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Read actual prepare arguments, including height overrides applied by other client mods. */
@Mixin(CloudRenderer.class)
abstract class SkyCloudRendererMixin {
    @Inject(method="prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",at=@At("HEAD"))
    private void gv2$capturePreparedClouds(int color,CloudStatus status,float height,int range,
                                         Vec3 camera,long gameTime,float partialTick,CallbackInfo ci){
        SkyCloudSettings.capturePrepared(color,status,height,range,camera,gameTime,partialTick);
    }
}
