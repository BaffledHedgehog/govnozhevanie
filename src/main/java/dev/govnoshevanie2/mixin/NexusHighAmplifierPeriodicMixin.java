package dev.govnoshevanie2.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.PoisonMobEffect;
import net.minecraft.world.effect.WitherMobEffect;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = {"net.minecraft.world.effect.PoisonMobEffect", "net.minecraft.world.effect.WitherMobEffect",
        "net.minecraft.world.effect.RegenerationMobEffect"})
abstract class NexusHighAmplifierPeriodicMixin {
    @Inject(method = "shouldApplyEffectTickThisTick", at = @At("HEAD"), cancellable = true)
    private void gv2$noWrappedCadence(int duration, int amplifier, CallbackInfoReturnable<Boolean> cir) {
        if (amplifier >= 32) cir.setReturnValue(true);
    }

    @Inject(method = "applyEffectTick", at = @At("HEAD"), cancellable = true)
    private void gv2$scaleBeyondVanillaTickRate(ServerLevel level, LivingEntity entity, int amplifier,
            CallbackInfoReturnable<Boolean> cir) {
        if (amplifier <= 255) return;
        float amount = gv2$power(amplifier);
        if ((Object) this instanceof PoisonMobEffect) {
            // Native Poison remains nonlethal even when one application exceeds the victim's health.
            float health = entity.getHealth();
            float damage = Math.min(amount, Math.min(Math.max(0, health - 1), Math.max(0, Math.nextDown(health))));
            if (damage > 0) entity.hurtServer(level, entity.damageSources().magic(), damage);
        } else if ((Object) this instanceof WitherMobEffect) {
            entity.hurtServer(level, entity.damageSources().wither(), amount);
        } else if (entity.getHealth() < entity.getMaxHealth()) entity.heal(amount);
        cir.setReturnValue(true);
    }

    @Unique private static float gv2$power(int amplifier) {
        // Only the float representation saturates. There is no configured effect-level ceiling.
        return (float) Math.min(Float.MAX_VALUE, Math.scalb(1.0, amplifier - 255));
    }
}
