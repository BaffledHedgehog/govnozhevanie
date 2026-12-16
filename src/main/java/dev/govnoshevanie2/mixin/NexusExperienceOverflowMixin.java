package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Widen only overflowing totals; native progress and level-growth processing is untouched. */
@Mixin(Player.class)
abstract class NexusExperienceOverflowMixin {
    @Shadow public int totalExperience;
    @Shadow public abstract int getScore();
    @Shadow public abstract void setScore(int value);

    @WrapOperation(method = "giveExperiencePoints", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(III)I"))
    private int gv2$widenExperienceTotal(int value, int minimum, int maximum, Operation<Integer> original,
            @Local(argsOnly = true) int amount) {
        long combined = (long) totalExperience + amount;
        if (combined <= Integer.MAX_VALUE && combined >= Integer.MIN_VALUE) return original.call(value, minimum, maximum);
        return (int) Math.max((long) minimum, Math.min((long) maximum, combined));
    }

    @Inject(method = "increaseScore", at = @At("HEAD"), cancellable = true)
    private void gv2$saturateOverflowingScore(int amount, CallbackInfo ci) {
        long combined = (long) getScore() + amount;
        if (combined <= Integer.MAX_VALUE && combined >= Integer.MIN_VALUE) return;
        setScore((int) Math.max((long) Integer.MIN_VALUE, Math.min((long) Integer.MAX_VALUE, combined)));
        ci.cancel();
    }
}
