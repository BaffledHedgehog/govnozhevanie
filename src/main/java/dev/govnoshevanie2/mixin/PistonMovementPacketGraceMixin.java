package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PistonMovementGrace;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A moving piston must not invalidate the client's jump during its short movement grace. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class PistonMovementPacketGraceMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void govnoshevanie2$keepPistonImpulseGrace(
            net.minecraft.network.protocol.game.ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (player.level().getServer().isSameThread() && PistonMovementGrace.exempts(player.getUUID()))
            player.applyPostImpulseGraceTime(2);
    }

    @Inject(method = "isEntityCollidingWithAnythingNew", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$allowChangingPistonCollision(LevelReader level, Entity entity, AABB previous,
            double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (entity instanceof ServerPlayer movedPlayer && PistonMovementGrace.exempts(movedPlayer.getUUID()))
            cir.setReturnValue(false);
    }
}
