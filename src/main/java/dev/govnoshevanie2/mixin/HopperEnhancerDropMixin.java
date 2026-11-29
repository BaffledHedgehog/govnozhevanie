package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.HopperEnhancers;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntity.class)
abstract class HopperEnhancerDropMixin {
    @Inject(method = "preRemoveSideEffects", at = @At("HEAD"))
    private void gv2$returnUpgrade(BlockPos pos, BlockState state, CallbackInfo ci) {
        if ((Object) this instanceof HopperBlockEntity hopper) HopperEnhancers.removed(hopper);
    }
}
