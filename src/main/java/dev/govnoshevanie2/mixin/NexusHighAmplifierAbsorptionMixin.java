package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(targets = "net.minecraft.world.effect.AbsorptionMobEffect")
abstract class NexusHighAmplifierAbsorptionMixin {
    @ModifyArg(method = "onEffectStarted", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(FF)F"), index = 1)
    private float gv2$positiveAbsorption(float original, @Local(argsOnly = true) int amplifier) {
        return amplifier >= Integer.MAX_VALUE / 4 ? (float) (4.0 * ((double) amplifier + 1)) : original;
    }
}
