package dev.govnoshevanie2.mixin;

import net.minecraft.util.Mth;
import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Preserve native hunger/saturation bounds when a valid int nutrition overflows the native sum. */
@Mixin(FoodData.class)
abstract class NexusFoodOverflowMixin {
    @Shadow private int foodLevel;
    @Shadow private float saturationLevel;

    @Inject(method = "add", at = @At("HEAD"), cancellable = true)
    private void gv2$widenOverflowingNutrition(int nutrition, float saturation, CallbackInfo ci) {
        long combined = (long) foodLevel + nutrition;
        if (combined <= Integer.MAX_VALUE && combined >= Integer.MIN_VALUE) return;
        foodLevel = (int) Math.max(0L, Math.min(20L, combined));
        saturationLevel = Mth.clamp(saturationLevel + saturation, 0, (float) foodLevel);
        ci.cancel();
    }
}
