package dev.govnoshevanie2.mixin;

import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
abstract class JukeboxHopperInsertionMixin {
    @Inject(method = "tryMoveInItem", at = @At("HEAD"), cancellable = true)
    private static void govnoshevanie2$insertOneRecord(
            Container source, Container destination, ItemStack offered, int slot, Direction face,
            CallbackInfoReturnable<ItemStack> cir) {
        if (!(destination instanceof JukeboxBlockEntity jukebox) || offered.getCount() <= 1
                || !jukebox.getItem(slot).isEmpty() || !jukebox.canPlaceItem(slot, offered)) return;
        if (jukebox instanceof WorldlyContainer sided && !sided.canPlaceItemThroughFace(slot, offered, face)) return;

        int capacity = Math.min(jukebox.getMaxStackSize(), offered.getMaxStackSize()) - jukebox.getItem(slot).getCount();
        int moved = Math.min(offered.getCount(), capacity);
        if (moved <= 0) return;

        jukebox.setItem(slot, offered.copyWithCount(moved));
        offered.shrink(moved);
        jukebox.setChanged();
        cir.setReturnValue(offered);
    }
}
