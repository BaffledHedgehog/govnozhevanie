package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Ronin;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Also catches a high-speed landing that crosses the threshold between AI ticks. */
@Mixin(LivingEntity.class)
abstract class RoninFallMixin {
    @Inject(method = "causeFallDamage", at = @At("HEAD"), cancellable = true)
    private void gv2$recoverRonin(double distance, float multiplier, DamageSource source, CallbackInfoReturnable<Boolean> result) {
        if (Ronin.recoverFallDamage((LivingEntity) (Object) this, distance)) result.setReturnValue(false);
    }
}
