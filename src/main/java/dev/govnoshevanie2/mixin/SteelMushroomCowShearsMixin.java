package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.SteelShearsAlias;
import net.minecraft.world.entity.animal.cow.MushroomCow;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Makes vanilla's exact Items.SHEARS check accept steel shears on mooshrooms. */
@Mixin(MushroomCow.class)
abstract class SteelMushroomCowShearsMixin {
    @Redirect(method = "mobInteract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Ljava/lang/Object;)Z"))
    private boolean govnoshevanie2$acceptSteelShears(ItemStack stack, Object expected) {
        return SteelShearsAlias.isShears(stack, expected);
    }
}
