package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.serialization.Codec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** This shared Details codec also persists potion-item custom effects and hidden effects. */
@Mixin(targets = "net.minecraft.world.effect.MobEffectInstance$Details")
abstract class NexusHighAmplifierCodecMixin {
    @ModifyExpressionValue(method = "lambda$static$1", at = @At(value = "FIELD",
            target = "Lnet/minecraft/util/ExtraCodecs;UNSIGNED_BYTE:Lcom/mojang/serialization/Codec;"))
    private static Codec<Integer> gv2$persistAmplifier(Codec<Integer> original) {
        return Codec.intRange(0, Integer.MAX_VALUE);
    }
}
