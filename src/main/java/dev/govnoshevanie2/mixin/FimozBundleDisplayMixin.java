package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.govnoshevanie2.FimozBundleCapacity;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.component.BundleContents;
import org.apache.commons.lang3.math.Fraction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Native bar, colors and model fullness retain their normal shape on the larger capacity. */
@Mixin(BundleItem.class)
abstract class FimozBundleDisplayMixin {
    @ModifyReturnValue(method = "getWeightSafe", at = @At("RETURN"))
    private static Fraction govnoshevanie2$relativeFullness(Fraction weight, BundleContents contents) {
        return weight.divideBy(Fraction.getFraction(FimozBundleCapacity.capacity(contents), 1));
    }
}
