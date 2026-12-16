package dev.govnoshevanie2.mixin;

import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Native constructors, copies and decoded Details retain the full nonnegative int amplifier. */
@Mixin(MobEffectInstance.class)
abstract class NexusHighAmplifierMixin {
    @ModifyConstant(method = "<init>(Lnet/minecraft/core/Holder;IIZZZLnet/minecraft/world/effect/MobEffectInstance;)V", constant = @Constant(intValue = 255))
    private int gv2$nativeAmplifier(int maximum) { return Integer.MAX_VALUE; }
}
