package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.CopperNetworks;
import dev.govnoshevanie2.PistonChunkGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Covers optimized callers, such as Lithium's wire evaluator, that bypass SignalGetter methods. */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class CopperBlockStateSignalMixin {
    @Inject(method = {"getSignal", "getDirectSignal"}, at = @At("HEAD"), cancellable = true)
    private void gv2$signal(BlockGetter level, BlockPos pos, Direction direction,
            CallbackInfoReturnable<Integer> result) {
        if (level instanceof ServerLevel serverLevel) {
            int signal = PistonChunkGuard.isLoaded(serverLevel, pos)
                    ? CopperNetworks.signal(serverLevel, pos, direction) : 0;
            if (signal >= 0) result.setReturnValue(signal);
        }
    }
}
