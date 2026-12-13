package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Machinegun;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class MachinegunHurtTimeMixin {
    @Shadow private int damageCooldownTime;
    @Inject(method="hurtServer",at=@At("RETURN"))
    private void gv2$shortArrowImmunity(ServerLevel world,DamageSource source,float amount,CallbackInfoReturnable<Boolean> result){
        if(!result.getReturnValueZ() || !(source.getDirectEntity() instanceof AbstractArrow arrow)
                || !arrow.entityTags().contains(Machinegun.ARROW_TAG))return;
        var victim=(LivingEntity)(Object)this;
        // Native cooldown accepts another full hit once its counter reaches 10.
        damageCooldownTime=Math.min(damageCooldownTime,14);
        victim.hurtDuration=Math.min(victim.hurtDuration,4);victim.hurtTime=Math.min(victim.hurtTime,4);
    }
}
