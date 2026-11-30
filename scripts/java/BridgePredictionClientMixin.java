package dev.govnoshevanie2.bridgesync.mixin;

import dev.govnoshevanie2.BridgeSyncClientProbe;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Record transient removal of predicted bridge blocks, including native ack reconciliation. */
@Mixin(ClientLevel.class)
abstract class BridgePredictionClientMixin {
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"))
    private void gv2$recordPredictionRollback(BlockPos pos, BlockState state, int flags, int recursion,
                                             CallbackInfoReturnable<Boolean> ci) {
        if (state.isAir() && !((ClientLevel) (Object) this).getBlockState(pos).isAir())
            BridgeSyncClientProbe.recordRollback(pos);
    }
}
