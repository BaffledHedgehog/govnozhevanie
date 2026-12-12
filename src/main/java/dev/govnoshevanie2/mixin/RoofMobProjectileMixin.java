package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.RoofMobProjectiles;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.function.Predicate;

/** Redirects a native hit before ProjectileUtil chooses the hit entity. */
@Mixin(ProjectileUtil.class)
abstract class RoofMobProjectileMixin {
    @Inject(method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;",
            at = @At("HEAD"))
    private static void gv2$redirectEntityHit(Level level, Entity projectile, Vec3 from, Vec3 to, AABB bounds,
                                               Predicate<Entity> canHit, float margin,
                                               CallbackInfoReturnable<EntityHitResult> cir) {
        RoofMobProjectiles.beforeHit(level, projectile, from, to, canHit, margin, null);
    }

    @Inject(method = "getManyEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;FLnet/minecraft/world/level/ClipContext$Block;ZZ)Ljava/util/Collection;",
            at = @At("HEAD"))
    private static void gv2$redirectManyEntityHit(Level level, Entity projectile, Vec3 from, Vec3 to, AABB bounds,
                                                  Predicate<Entity> canHit, float margin, ClipContext.Block blockMode,
                                                  boolean includeFluids, boolean onlyFirstHit,
                                                  CallbackInfoReturnable<Collection<EntityHitResult>> cir) {
        RoofMobProjectiles.beforeHit(level, projectile, from, to, canHit, margin, blockMode);
    }
}
