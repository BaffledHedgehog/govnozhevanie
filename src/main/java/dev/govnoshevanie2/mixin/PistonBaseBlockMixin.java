package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PistonChunkGuard;

import dev.govnoshevanie2.OreOrigins;
import dev.govnoshevanie2.PistonBlockEntities;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.SignalGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value=PistonBaseBlock.class,priority=1100)
abstract class PistonBaseBlockMixin {
    @WrapMethod(method="moveBlocks")
    private boolean gv2$moveCargo(Level level,BlockPos pos,Direction direction,boolean extending,Operation<Boolean> original){
        return dev.govnoshevanie2.PistonLinks.operation(level,direction,extending,()->PistonBlockEntities.operation(level,()->original.call(level,pos,direction,extending)));
    }
    @WrapOperation(method="moveBlocks",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;setBlockEntity(Lnet/minecraft/world/level/block/entity/BlockEntity;)V"))
    private void gv2$claimCargo(Level level,BlockEntity entity,Operation<Void> original){
        PistonBlockEntities.attach(level,entity);original.call(level,entity);
    }
    @Inject(method = "triggerEvent", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$keepHeadInLoadedChunk(BlockState state, Level level, BlockPos pos,
            int event, int data, CallbackInfoReturnable<Boolean> cir) {
        if (!PistonChunkGuard.isLoaded(level, pos)
                || !PistonChunkGuard.isLoaded(level, pos.relative(state.getValue(PistonBaseBlock.FACING))))
            cir.setReturnValue(false);
    }

    @Redirect(method = "triggerEvent", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getPistonPushReaction()Lnet/minecraft/world/level/material/PushReaction;"))
    private PushReaction govnoshevanie2$pullLodestone(BlockState state) {
        return state.is(Blocks.LODESTONE) || PistonBlockEntities.single(state) ? PushReaction.PUSH_PULL : state.getPistonPushReaction();
    }

    @Inject(method = "moveBlocks(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Z)Z",
            at = @At("HEAD"))
    private void govnoshevanie2$beginOreOriginCapture(Level level, BlockPos pos, Direction direction,
                                                       boolean extending, CallbackInfoReturnable<Boolean> cir) {
        OreOrigins.beginPistonMove(level);
        dev.govnoshevanie2.PistonMotion.begin(level, pos);
    }

    @Inject(method = "isPushable(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;ZLnet/minecraft/core/Direction;)Z",
            at = @At("HEAD"), cancellable = true)
    private static void govnoshevanie2$allowLodestone(BlockState state, Level level, BlockPos pos,
                                                       Direction movementDirection, boolean destroyBlocks,
                                                       Direction pistonDirection, CallbackInfoReturnable<Boolean> cir) {
        // Native shulker DESTROY handling runs before the normal block-entity ban.
        if (state.hasBlockEntity() && !(state.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock)) {
            cir.setReturnValue(PistonBlockEntities.canMove(state,level,pos,movementDirection));
            return;
        }
        if (!state.is(Blocks.LODESTONE)) return;

        int y = pos.getY();
        if (y < level.getMinY() || y > level.getMaxY() || !level.getWorldBorder().isWithinBounds(pos)
                || movementDirection == Direction.DOWN && y == level.getMinY()
                || movementDirection == Direction.UP && y == level.getMaxY()
                || state.getDestroySpeed(level, pos) == -1.0F) return;

        // Lodestone is registered with PushReaction.IMMOVEABLE. Keep vanilla's bounds and
        // unbreakable checks, but allow pistons to move this ordinary block.
        cir.setReturnValue(true);
    }

    @Redirect(method = {
            "moveBlocks(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Z)Z",
            "triggerEvent(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;II)Z",
            "checkIfExtend(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"
    },
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState govnoshevanie2$readWithoutLoadingChunks(Level level, BlockPos pos) {
        if (!PistonChunkGuard.isLoaded(level, pos)) return Blocks.OBSIDIAN.defaultBlockState();
        return level.getBlockState(pos);
    }

    @Redirect(method = "getNeighborSignal(Lnet/minecraft/world/level/SignalGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/SignalGetter;hasSignal(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"))
    private boolean govnoshevanie2$ignoreSignalFromUnloadedChunk(SignalGetter getter, BlockPos pos, Direction direction) {
        if (getter instanceof Level level && !PistonChunkGuard.isLoaded(level, pos)) return false;
        return getter.hasSignal(pos, direction);
    }

    @Redirect(method = {
            "moveBlocks(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Z)Z",
            "triggerEvent(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;II)Z",
            "checkIfExtend(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"
    }, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"))
    private BlockEntity govnoshevanie2$getBlockEntityWithoutLoading(Level level, BlockPos pos) {
        if (!PistonChunkGuard.isLoaded(level, pos)) return null;
        return level.getBlockEntity(pos);
    }

    @Redirect(method = "moveBlocks(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Z)Z",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/piston/PistonStructureResolver;getToPush()Ljava/util/List;"))
    private List<BlockPos> govnoshevanie2$captureOreOrigins(PistonStructureResolver resolver,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) Level level) {
        var sources = OreOrigins.capturePistonSources(resolver.getToPush());
        if (level instanceof ServerLevel server) dev.govnoshevanie2.PistonMotion.prepare(server, sources);
        dev.govnoshevanie2.PistonLinks.capture(level,sources);
        PistonBlockEntities.capture(level,sources);
        return sources;
    }

    @Inject(method = "moveBlocks(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Z)Z",
            at = @At("RETURN"))
    private void govnoshevanie2$endOreOriginCapture(Level level, BlockPos pos, Direction direction,
                                                     boolean extending, CallbackInfoReturnable<Boolean> cir) {
        dev.govnoshevanie2.PistonMotion.finish(level, pos, direction, extending, cir.getReturnValueZ());
        OreOrigins.endPistonMove();
    }
}
