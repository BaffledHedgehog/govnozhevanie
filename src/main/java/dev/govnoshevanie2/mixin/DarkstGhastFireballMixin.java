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
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Keeps Ghast's native charge timing and substitutes only the marked mob's projectile. */
@Mixin(targets = "net.minecraft.world.entity.monster.Ghast$GhastShootFireballGoal")
public abstract class DarkstGhastFireballMixin {
    @Shadow @Final private Ghast ghast;

    @ModifyConstant(method = "tick", constant = @Constant(doubleValue = 4096.0))
    private double gv2$darkstFireballSquaredRange(double range) {
        return Darkst.isDarkst(ghast) ? 262144.0 : range;
    }

    @ModifyConstant(method = "tick", constant = @Constant(doubleValue = 64.0))
    private double gv2$darkstFireballRange(double range) {
        return Darkst.isDarkst(ghast) ? 512.0 : range;
    }

    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;levelEvent(Lnet/minecraft/world/entity/Entity;ILnet/minecraft/core/BlockPos;I)V"))
    private void gv2$darkstVoice(Level level,Entity listener,int event,net.minecraft.core.BlockPos pos,int data,Operation<Void> original) {
        if(Darkst.isDarkst(ghast)&&(event==1015||event==1016)) {
            ghast.playSound(event==1015?dev.govnoshevanie2.Content.DARKST_WARN:dev.govnoshevanie2.Content.DARKST_SHOOT,10,1);
        }else original.call(level,listener,event,pos,data);
    }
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
