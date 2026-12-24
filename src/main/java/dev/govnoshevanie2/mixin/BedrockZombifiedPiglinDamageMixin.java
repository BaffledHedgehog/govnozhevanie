package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.govnoshevanie2.BedrockZombifiedPiglin;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class BedrockZombifiedPiglinDamageMixin {
    @ModifyExpressionValue(method = "actuallyHurt", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/LivingEntity;getDamageAfterMagicAbsorb(Lnet/minecraft/world/damagesource/DamageSource;F)F"))
    private float gv2$capActualDamage(float amount, net.minecraft.server.level.ServerLevel level,
                                    DamageSource source, float incomingDamage) {
        return BedrockZombifiedPiglin.capActualDamage((LivingEntity)(Object)this, source, amount);
    }
}
