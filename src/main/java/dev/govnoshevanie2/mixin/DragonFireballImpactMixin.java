package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndDragonMechanics;
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DragonFireball.class)
abstract class DragonFireballImpactMixin {
    @Inject(method = "onHit", at = @At("HEAD"), cancellable = true)
    private void gv2$ignoreDragonParts(HitResult result, CallbackInfo ci) {
        if (result instanceof EntityHitResult hit && EndDragonMechanics.isDragonBody(hit.getEntity())) ci.cancel();
    }
}
