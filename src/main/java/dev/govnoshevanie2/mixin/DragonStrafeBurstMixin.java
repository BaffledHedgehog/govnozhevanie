package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.govnoshevanie2.EndDragonMechanics;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonStrafePlayerPhase;
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DragonStrafePlayerPhase.class)
abstract class DragonStrafeBurstMixin {
    @WrapOperation(method = "doServerTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean gv2$burst(ServerLevel level, Entity projectile, Operation<Boolean> original) {
        if (projectile instanceof DragonFireball ball && ball.getOwner() instanceof EnderDragon owner
                && EndDragonMechanics.isPhantom(owner)) return false;
        boolean added = original.call(level, projectile);
        if (added && projectile instanceof DragonFireball ball) EndDragonMechanics.addFireballs(level, ball);
        return added;
    }
}
