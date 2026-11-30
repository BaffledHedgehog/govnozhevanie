package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndDragonMechanics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Projectile.class)
abstract class DragonFireballCollisionMixin {
    @Inject(method = "canHitEntity", at = @At("HEAD"), cancellable = true)
    private void gv2$ignoreDragon(Entity target, CallbackInfoReturnable<Boolean> cir) {
        if ((Object)this instanceof DragonFireball && EndDragonMechanics.isDragonBody(target)) cir.setReturnValue(false);
    }
}
