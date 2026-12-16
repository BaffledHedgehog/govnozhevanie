package dev.govnoshevanie2.mixin;

import net.minecraft.world.item.enchantment.LevelBasedValue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native integer squaring otherwise overflows above enchantment level 46340. */
@Mixin(LevelBasedValue.LevelsSquared.class)
public abstract class NexusSquaredEnchantmentValueMixin {
    @Shadow @Final private float added;

    @Inject(method="calculate",at=@At("HEAD"),cancellable=true)
    private void gv2$floatSquare(int level,CallbackInfoReturnable<Float> cir) {
        // Retain vanilla rounding for ordinary levels; only replace its overflowing path.
        if(level>46340||level< -46340)cir.setReturnValue((float)level*(float)level+added);
    }
}
