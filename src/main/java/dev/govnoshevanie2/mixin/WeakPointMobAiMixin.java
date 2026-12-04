package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.WeakPoints;
import net.minecraft.world.entity.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Freeze decisions and voluntary movement only; native travel, gravity and knockback still tick. */
@Mixin(Mob.class)
abstract class WeakPointMobAiMixin {
    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void gv2$stunnedAi(CallbackInfo ci) {
        var mob = (Mob) (Object) this;
        if (WeakPoints.stunned(mob)) {
            mob.setTarget(null); mob.getNavigation().stop(); mob.setSpeed(0);
            mob.xxa = 0; mob.yya = 0; mob.zza = 0;
            ci.cancel();
        }
    }
    @Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
    private void gv2$stunnedTarget(LivingEntity target, CallbackInfo ci) {
        if (target != null && WeakPoints.stunned((Mob) (Object) this)) ci.cancel();
    }
}
