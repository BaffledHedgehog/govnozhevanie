package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.govnoshevanie2.HopperEnhancers;
import dev.govnoshevanie2.MachineInventory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep vanilla ticking and redstone gates; accelerate only native transfer operations. */
@Mixin(value = HopperBlockEntity.class, priority = 1100)
abstract class HopperEnhancerMixin {
    @Shadow private static Container getAttachedContainer(Level level, BlockPos pos, HopperBlockEntity hopper) { throw new AssertionError(); }
    @Shadow private static Container getSourceContainer(Level level, Hopper hopper, BlockPos pos, BlockState state) { throw new AssertionError(); }

    @ModifyExpressionValue(method = "pushItemsTick", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;cooldownTime:I"))
    private static int gv2$firstWorkTick(int cooldown, Level level, BlockPos pos, BlockState state, HopperBlockEntity hopper) {
        return HopperEnhancers.enhanced(hopper) ? Math.min(1, cooldown) : cooldown;
    }
    @ModifyVariable(method = "setCooldown", at = @At("HEAD"), argsOnly = true)
    private int gv2$fastCooldown(int cooldown) {
        return HopperEnhancers.enhanced((HopperBlockEntity) (Object) this) ? Math.min(1, cooldown) : cooldown;
    }
    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
    private static void gv2$immediatePickup(Level world, BlockPos pos, BlockState state, Entity entity,
                                           HopperBlockEntity hopper, CallbackInfo ci) {
        if (!(world instanceof ServerLevel) || !(entity instanceof ItemEntity item)
                || !HopperEnhancers.enhanced(hopper)) return;
        // Contact intake is independent of the output cooldown. Native entityInside
        // calls tryMoveItems, which skips intake after a transfer in the same tick
        // and can also cause another output transfer. Keep output on the native ticker.
        ci.cancel();
        if (!state.getValue(HopperBlock.ENABLED) || item.isRemoved() || item.getItem().isEmpty()
                || !item.getBoundingBox().move(-pos.getX(), -pos.getY(), -pos.getZ()).intersects(hopper.getSuckAabb())
                || !hopper.hasAnyMatching(stack -> stack.isEmpty() || stack.getCount() < stack.getMaxStackSize())) return;
        HopperBlockEntity.addItem(hopper, item);
    }
    @Inject(method = "ejectItems", at = @At("HEAD"), cancellable = true)
    private static void gv2$pushStack(Level world, BlockPos pos, HopperBlockEntity hopper, CallbackInfoReturnable<Boolean> cir) {
        if (!HopperEnhancers.enhanced(hopper) || !(world instanceof ServerLevel level)) return;
        var face = hopper.getBlockState().getValue(HopperBlock.FACING);
        if (!MachineInventory.loadedContainerPosition(level, pos.relative(face))) { cir.setReturnValue(false); return; }
        var destination = getAttachedContainer(world, pos, hopper);
        cir.setReturnValue(destination != null && MachineInventory.transferStack(hopper, destination, null, face.getOpposite()) > 0);
    }
    @Inject(method = "suckInItems", at = @At("HEAD"), cancellable = true)
    private static void gv2$pullStack(Level world, Hopper target, CallbackInfoReturnable<Boolean> cir) {
        if (!(target instanceof HopperBlockEntity hopper) || !HopperEnhancers.enhanced(hopper)
                || !(world instanceof ServerLevel level)) return;
        var above = hopper.getBlockPos().above();
        if (!MachineInventory.loadedContainerPosition(level, above)) { cir.setReturnValue(false); return; }
        var state = level.getBlockState(above);
        var source = getSourceContainer(level, hopper, above, state);
        if (source != null) { cir.setReturnValue(MachineInventory.transferStack(source, hopper, Direction.DOWN, null) > 0); return; }
        if (state.isCollisionShapeFullBlock(level, above) && !state.is(BlockTags.DOES_NOT_BLOCK_HOPPERS)) { cir.setReturnValue(false); return; }
        for (var item : HopperBlockEntity.getItemsAtAndAbove(world, hopper)) {
            int count = item.getItem().getCount();
            HopperBlockEntity.addItem(hopper, item);
            if (item.isRemoved() || item.getItem().getCount() < count) { cir.setReturnValue(true); return; }
        }
        cir.setReturnValue(false);
    }
}
