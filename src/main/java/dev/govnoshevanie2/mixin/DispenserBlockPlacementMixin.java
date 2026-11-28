package dev.govnoshevanie2.mixin;

import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Try native BlockItem placement in front of a dispenser after native behaviors decline the item. */
@Mixin(DefaultDispenseItemBehavior.class)
abstract class DispenserBlockPlacementMixin {
    @Inject(method = "execute", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$placeBlockItem(BlockSource source, ItemStack stack,
                                                CallbackInfoReturnable<ItemStack> callback) {
        // Only the registry's ordinary fallback behavior reaches this branch. Specialized item
        // behaviors may inherit this implementation and must retain their native behavior.
        if (((Object) this).getClass() != DefaultDispenseItemBehavior.class
                || !source.state().is(Blocks.DISPENSER) || stack.isEmpty()
                || !(stack.getItem() instanceof BlockItem blockItem)) return;

        var level = source.level();
        Direction facing = source.state().getValue(DispenserBlock.FACING);
        var target = source.pos().relative(facing);
        // Do not request an unloaded destination or bypass the world's placement bounds.
        if (level.isOutsideBuildHeight(target) || !level.getWorldBorder().isWithinBounds(target)
                || !level.hasChunkAt(target)) return;

        var context = new DirectionalPlaceContext(level, target, facing, stack, facing);
        var result = blockItem.place(context);
        if (result.consumesAction()) callback.setReturnValue(stack);
    }
}
