package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.SteelShearsAlias;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.PumpkinBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Makes vanilla's exact Items.SHEARS check accept steel shears when carving pumpkins. */
@Mixin(PumpkinBlock.class)
abstract class SteelPumpkinShearsMixin {
    @Redirect(method = "useItemOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Ljava/lang/Object;)Z"))
    private boolean govnoshevanie2$acceptSteelShears(ItemStack stack, Object expected) {
        return SteelShearsAlias.isShears(stack, expected);
    }
}
