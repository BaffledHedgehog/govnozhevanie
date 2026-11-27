package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PistonChunkGuard;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(PistonStructureResolver.class)
abstract class PistonStructureResolverMixin {
    @Shadow @Final private Level level;
    @Shadow @Final private BlockPos pistonPos;
    @Shadow @Final private Direction pistonDirection;
    @Shadow @Final private BlockPos startPos;
    @Shadow public abstract Direction getPushDirection();
    @Shadow public abstract List<BlockPos> getToPush();
    @Shadow public abstract List<BlockPos> getToDestroy();

    @ModifyExpressionValue(method = "addBlockLine(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
            at = @At(value = "CONSTANT", args = "intValue=12"))
    private int govnoshevanie2$raisePushLimit(int limit) {
        return 256;
    }

    @Redirect(method = {
            "resolve()Z",
            "addBlockLine(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
            "addBranchingBlocks(Lnet/minecraft/core/BlockPos;)Z"
    }, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState govnoshevanie2$readOnlyLoadedChunk(Level level, BlockPos pos) {
        if (!PistonChunkGuard.isLoaded(level, pos)) return Blocks.OBSIDIAN.defaultBlockState();
        return level.getBlockState(pos);
    }

    @Inject(method = "resolve()Z", at = @At("RETURN"), cancellable = true)
    private void govnoshevanie2$validatePushDestinations(CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue()) return;
        if (!PistonChunkGuard.isLoaded(level, pistonPos)
                || !PistonChunkGuard.isLoaded(level, pistonPos.relative(pistonDirection))
                || !PistonChunkGuard.isLoaded(level, startPos)) {
            cir.setReturnValue(false);
            return;
        }
        Direction direction = getPushDirection();
        for (BlockPos source : getToPush()) {
            if (!PistonChunkGuard.isLoaded(level, source)
                    || !PistonChunkGuard.isLoaded(level, source.relative(direction))) {
                cir.setReturnValue(false);
                return;
            }
        }
        for (BlockPos destroyed : getToDestroy()) {
            if (!PistonChunkGuard.isLoaded(level, destroyed)) {
                cir.setReturnValue(false);
                return;
            }
        }
    }
}
