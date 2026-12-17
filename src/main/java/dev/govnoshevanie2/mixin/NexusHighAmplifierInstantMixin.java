package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusAbilityRuntime;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.world.effect.HealOrHarmMobEffect")
abstract class NexusHighAmplifierInstantMixin {
    @Shadow @Final private boolean isHarm;

    @Inject(method = "applyEffectTick", at = @At("HEAD"), cancellable = true)
    private void gv2$directPower(ServerLevel level, LivingEntity entity, int amplifier, CallbackInfoReturnable<Boolean> cir) {
        var effect=isHarm?MobEffects.INSTANT_DAMAGE:MobEffects.INSTANT_HEALTH;
        if(!entity.hasEffect(effect)&&NexusAbilityRuntime.cancelIncomingEffect(entity,effect)){cir.setReturnValue(true);return;}
        if (amplifier < 29) return;
        gv2$apply(level, null, null, entity, amplifier, 1);
        cir.setReturnValue(true);
    }

    @Inject(method = "applyInstantaneousEffect", at = @At("HEAD"), cancellable = true)
    private void gv2$splashPower(ServerLevel level, Entity source, Entity owner, LivingEntity entity,
            int amplifier, double proximity, CallbackInfo ci) {
        if(proximity>0&&NexusAbilityRuntime.cancelIncomingEffect(entity,isHarm?MobEffects.INSTANT_DAMAGE:MobEffects.INSTANT_HEALTH)){ci.cancel();return;}
        if (amplifier < 29) return;
        gv2$apply(level, source, owner, entity, amplifier, proximity);
        ci.cancel();
    }

    @Unique private void gv2$apply(ServerLevel level, Entity source, Entity owner, LivingEntity entity,
            int amplifier, double proximity) {
        if (!(proximity > 0)) return;
        boolean heal = isHarm == entity.isInvertedHealAndHarm();
        double scaled = Math.scalb(proximity * (heal ? 4.0 : 6.0), amplifier);
        float amount = (float) Math.min(Float.MAX_VALUE, Math.floor(scaled + .5));
        if (heal) entity.heal(amount);
        else entity.hurtServer(level, source == null ? entity.damageSources().magic()
                : entity.damageSources().indirectMagic(source, owner), amount);
    }
}
