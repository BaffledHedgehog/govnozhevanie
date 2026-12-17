package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusAbilityRuntime;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Base instantaneous route (for example saturation); heal/harm overrides have their own hook. */
@Mixin(value=MobEffect.class,priority=1100)
abstract class NexusRelicInstantEffectMixin {
    @Inject(method="applyInstantaneousEffect",at=@At("HEAD"),cancellable=true)
    private void gv2$instant(ServerLevel level,Entity source,Entity owner,LivingEntity recipient,int amplifier,double proximity,CallbackInfo callback){
        if(proximity>0&&NexusAbilityRuntime.cancelIncomingEffect(recipient,BuiltInRegistries.MOB_EFFECT.wrapAsHolder((MobEffect)(Object)this)))callback.cancel();
    }
}
