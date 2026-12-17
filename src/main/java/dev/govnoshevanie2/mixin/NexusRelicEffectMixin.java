package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusAbilityRuntime;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Cancel before effect attributes, scheduled damage or native refresh callbacks run. */
@Mixin(value=LivingEntity.class,priority=1100)
abstract class NexusRelicEffectMixin {
    @Inject(method="addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",at=@At("HEAD"),cancellable=true)
    private void gv2$incoming(MobEffectInstance effect,Entity source,CallbackInfoReturnable<Boolean> callback){
        var actor=(LivingEntity)(Object)this;
        if(actor.canBeAffected(effect)&&NexusAbilityRuntime.cancelIncomingEffect(actor,effect.getEffect()))callback.setReturnValue(false);
    }
    @Inject(method="forceAddEffect",at=@At("HEAD"),cancellable=true)
    private void gv2$forcedIncoming(MobEffectInstance effect,Entity source,CallbackInfo callback){
        var actor=(LivingEntity)(Object)this;
        if(actor.canBeAffected(effect)&&NexusAbilityRuntime.cancelIncomingEffect(actor,effect.getEffect()))callback.cancel();
    }
}
