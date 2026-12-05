package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ShoeCoversItem;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
abstract class ShoeCoversDropMixin {
    @Inject(method = "setItem", at = @At("HEAD"))
    private void gv2$shoeDrop(ItemStack stack, CallbackInfo ci) { ShoeCoversItem.normalize(stack, false); }
}
