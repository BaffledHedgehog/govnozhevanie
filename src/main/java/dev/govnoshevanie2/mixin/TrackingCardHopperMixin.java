package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.SurveillanceCameras;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Purges revocations at the next native hopper transfer, without scanning loaded chunks. */
@Mixin(HopperBlockEntity.class)
abstract class TrackingCardHopperMixin {
    @Shadow private static Container getAttachedContainer(Level level, BlockPos pos, HopperBlockEntity hopper) { throw new AssertionError(); }
    @Shadow private static Container getSourceContainer(Level level, Hopper hopper, BlockPos pos, BlockState state) { throw new AssertionError(); }

    @Inject(method = "ejectItems", at = @At("HEAD"))
    private static void gv2PruneOutput(Level level, BlockPos pos, HopperBlockEntity hopper,
                                       CallbackInfoReturnable<Boolean> callback) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        var server = serverLevel.getServer();
        SurveillanceCameras.pruneContainer(hopper, server);
        var state = level.getBlockState(pos);
        var output = pos.relative(state.getValue(HopperBlock.FACING));
        if (level.hasChunkAt(output)) {
            var destination = getAttachedContainer(level, pos, hopper);
            if (destination != null) SurveillanceCameras.pruneContainer(destination, server);
        }
    }

    @Inject(method = "suckInItems", at = @At("HEAD"))
    private static void gv2PruneInput(Level level, Hopper target, CallbackInfoReturnable<Boolean> callback) {
        if (!(level instanceof ServerLevel serverLevel) || !(target instanceof HopperBlockEntity hopper)) return;
        var server = serverLevel.getServer();
        SurveillanceCameras.pruneContainer(hopper, server);
        var pos = hopper.getBlockPos();
        var input = pos.above();
        if (level.hasChunkAt(input)) {
            var source = getSourceContainer(level, hopper, input, level.getBlockState(input));
            if (source != null) SurveillanceCameras.pruneContainer(source, server);
        }
    }
}
