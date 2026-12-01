package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.OreOrigins;
import dev.govnoshevanie2.PistonMovementGrace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PistonMovingBlockEntity.class)
abstract class PistonMovingBlockEntityMixin {
    /** Apply vanilla's short impulse window to a server-applied piston displacement. */
    @Inject(method = "moveEntityByPiston", at = @At("RETURN"))
    private static void govnoshevanie2$allowPistonImpulse(Direction direction, Entity entity,
            double distance, Direction pistonDirection, CallbackInfo ci) {
        if (distance > 0 && entity instanceof ServerPlayer player) {
            player.applyPostImpulseGraceTime(2);
            PistonMovementGrace.grant(player);
        }
    }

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
        if (!level.isClientSide()) {
            // A player jumping off a carried block may not receive a MoverType.PISTON move.
            // This small support volume is queried only while this piston block entity updates.
            AABB support = new AABB(pos).inflate(0.01, 0.05, 0.01).expandTowards(0, 1.5, 0);
            for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, support)) {
                PistonMovementGrace.grant(player);
            }
        }
        OreOrigins.finishPistonMove(level, pos, moving.getMovedState(), moving);
        dev.govnoshevanie2.CopperNetworks.finishedPiston(moving);
    }
}
