package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.dispenser.OptionalDispenseItemBehavior;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Place BlockItems natively before dispenser behaviors eject or otherwise handle them. */
@Mixin(DefaultDispenseItemBehavior.class)
abstract class DispenserBlockPlacementMixin {
    @WrapOperation(method = "dispense", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/dispenser/DefaultDispenseItemBehavior;execute(Lnet/minecraft/core/dispenser/BlockSource;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack govnoshevanie2$placeBlockItem(DefaultDispenseItemBehavior behavior, BlockSource source, ItemStack stack,
                                                     Operation<ItemStack> original) {
        // Run at the shared entry point so BlockItems with specialized dispense behaviors are
        // placed too. Dropper ejection remains vanilla behavior.
        if (!source.state().is(Blocks.DISPENSER) || stack.isEmpty()
                || !(stack.getItem() instanceof BlockItem blockItem)) return original.call(behavior, source, stack);

        var level = source.level();
        Direction facing = source.state().getValue(DispenserBlock.FACING);
        var target = source.pos().relative(facing);
        // Do not request an unloaded destination or bypass the world's placement bounds.
        if (level.isOutsideBuildHeight(target) || !level.getWorldBorder().isWithinBounds(target)
                || !level.hasChunkAt(target)) return original.call(behavior, source, stack);

        var context = new DirectionalPlaceContext(level, target, facing, stack, facing);
        var result = blockItem.place(context);
        if (!result.consumesAction()) return original.call(behavior, source, stack);
        if (behavior instanceof OptionalDispenseItemBehavior optional) optional.setSuccess(true);
        return stack;
    }
}
