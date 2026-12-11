package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhantomMining;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Level.class)
abstract class PhantomSkyDarkenMixin {
    @Shadow private int skyDarken;
    @Inject(method = "updateSkyBrightness", at = @At("RETURN"))
    private void gv2$phantomSolarNightBrightness(CallbackInfo ci) {
        if ((Object) this instanceof ServerLevel level && PhantomMining.solarNight(level)) skyDarken = Math.max(skyDarken, 11);
    }
    @Inject(method = "isBrightOutside", at = @At("HEAD"), cancellable = true)
    private void gv2$phantomSolarNightOutside(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerLevel level && PhantomMining.solarNight(level)) cir.setReturnValue(false);
    }
    @Inject(method = "getSkyDarken", at = @At("RETURN"), cancellable = true)
    private void gv2$phantomSolarNightSkyDarken(CallbackInfoReturnable<Integer> cir) {
        if ((Object) this instanceof ServerLevel level && PhantomMining.solarNight(level)) {
            cir.setReturnValue(Math.max(cir.getReturnValue(), 11));
        }
    }
}
