package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ShoeCoversItem;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
abstract class ShoeCoversCursorMixin {
    @Inject(method = "setCarried", at = @At("HEAD"))
    private void gv2$shoeCursor(ItemStack stack, CallbackInfo ci) { ShoeCoversItem.normalize(stack, false); }
}
