package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.Darkst;
import dev.govnoshevanie2.DarkstBlackHoles;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps Ghast's native charge timing and substitutes only the marked mob's projectile. */
@Mixin(targets = "net.minecraft.world.entity.monster.Ghast$GhastShootFireballGoal")
public abstract class DarkstGhastFireballMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean gv2$darkstBlackHole(Level level, Entity projectile, Operation<Boolean> original) {
        if (projectile instanceof LargeFireball fireball && fireball.getOwner() instanceof Ghast ghast
                && Darkst.isDarkst(ghast)) {
            DarkstBlackHoles.fire(ghast, fireball.position(), fireball.getDeltaMovement());
            return true;
        }
        return original.call(level, projectile);
    }
}
