package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ConveyorSorterBlock;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemFrame.class)
abstract class ConveyorSorterFrameItemMixin {
    @Inject(method="getFrameItemStack",at=@At("HEAD"),cancellable=true)
    private void gv2$noFreeFrameDrop(CallbackInfoReturnable<ItemStack> cir){
        if(((ItemFrame)(Object)this).entityTags().contains(ConveyorSorterBlock.FRAME_TAG))
            cir.setReturnValue(ItemStack.EMPTY);
    }
}
