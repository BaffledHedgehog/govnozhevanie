package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.OreOrigins;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PistonMovingBlockEntity.class)
abstract class PistonMovingBlockEntityMixin {
    @Inject(method = "setLevel(Lnet/minecraft/world/level/Level;)V", at = @At("RETURN"))
    private void govnoshevanie2$captureOreOrigin(Level level, CallbackInfo ci) {
        if (!level.isClientSide()) OreOrigins.capturePistonOrigin((PistonMovingBlockEntity) (Object) this);
    }

    @Inject(method = "finalTick()V", at = @At("RETURN"))
    private void govnoshevanie2$restoreForcedOreOrigin(CallbackInfo ci) {
        PistonMovingBlockEntity moving = (PistonMovingBlockEntity) (Object) this;
        Level level = moving.getLevel();
        if (level != null) {
            OreOrigins.finishPistonMove(level, moving.getBlockPos(), moving.getMovedState(), moving);
            dev.govnoshevanie2.CopperNetworks.finishedPiston(moving);
        }
    }

    @Inject(method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/piston/PistonMovingBlockEntity;)V",
            at = @At("RETURN"))
    private static void govnoshevanie2$restoreCompletedOreOrigin(Level level, BlockPos pos, BlockState state,
                                                                   PistonMovingBlockEntity moving, CallbackInfo ci) {
        OreOrigins.finishPistonMove(level, pos, moving.getMovedState(), moving);
        dev.govnoshevanie2.CopperNetworks.finishedPiston(moving);
    }
}
