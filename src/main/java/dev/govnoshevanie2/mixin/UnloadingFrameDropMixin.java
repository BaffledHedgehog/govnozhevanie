package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Content;
import dev.govnoshevanie2.UnloadingFrames;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemFrame.class)
abstract class UnloadingFrameDropMixin {
    @Inject(method = "getFrameItemStack", at = @At("HEAD"), cancellable = true)
    private void gv2$keepFrameVariant(CallbackInfoReturnable<ItemStack> cir) {
        if (UnloadingFrames.isUnloading((ItemFrame) (Object) this)) cir.setReturnValue(new ItemStack(Content.UNLOADING_FRAME));
    }
}
