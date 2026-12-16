package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.NexusProjectileChildren;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Projectile.class)
abstract class NexusProjectileChildrenMixin {
    @WrapOperation(method = "hitTargetOrDeflectSelf", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/Projectile;onHit(Lnet/minecraft/world/phys/HitResult;)V"))
    private void gv2$inheritImpactChildren(Projectile projectile, HitResult hit, Operation<Void> original) {
        Projectile previous = NexusProjectileChildren.begin(projectile);
        try { original.call(projectile, hit); }
        finally { NexusProjectileChildren.end(previous); }
    }
}
