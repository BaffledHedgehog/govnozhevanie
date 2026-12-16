package dev.govnoshevanie2.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.world.effect.SaturationMobEffect")
abstract class NexusHighAmplifierSaturationMixin {
    @Inject(method = "applyEffectTick", at = @At("HEAD"), cancellable = true)
    private void gv2$positiveNutrition(ServerLevel level, LivingEntity entity, int amplifier, CallbackInfoReturnable<Boolean> cir) {
        if (amplifier < Integer.MAX_VALUE - 20) return;
        if (entity instanceof Player player) {
            var food = player.getFoodData();
            long nutrition = (long) amplifier + 1;
            // These are the native food/saturation limits, with the overflowing sum widened.
            food.setFoodLevel((int) Math.min(20L, food.getFoodLevel() + nutrition));
            food.setSaturation((float) Math.min(food.getFoodLevel(), food.getSaturationLevel() + 2.0 * nutrition));
        }
        cir.setReturnValue(true);
    }
}
