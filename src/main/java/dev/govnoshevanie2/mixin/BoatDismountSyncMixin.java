package dev.govnoshevanie2.mixin;

import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/** Finalizes a boat dismount after vanilla chose and applied its exit position. */
@Mixin(LivingEntity.class)
public abstract class BoatDismountSyncMixin {
    private static final double HULL_CLEARANCE = 0.05;

    @Inject(method = "dismountVehicle(Lnet/minecraft/world/entity/Entity;)V", at = @At("TAIL"))
    private void govnoshevanie2$syncBoatDismount(Entity vehicle, CallbackInfo ci) {
        LivingEntity passenger = (LivingEntity) (Object) this;
        if (!(vehicle instanceof AbstractBoat boat)
                || !(passenger instanceof ServerPlayer player)
                || !(boat.level() instanceof ServerLevel level)
                || boat.isRemoved()
                || player.isRemoved()
                || player.getVehicle() != null) {
            return;
        }

        boolean corrected = govnoshevanie2$moveWaterDismountAboveHull(player, boat, level);
        player.connection.send(new ClientboundSetPassengersPacket(boat));
        player.connection.send(ClientboundTeleportEntityPacket.teleport(
                boat.getId(), PositionMoveRotation.of(boat), Set.<Relative>of(), boat.onGround()));
        if (corrected) {
            player.connection.teleport(PositionMoveRotation.of(player), Set.<Relative>of());
        }
    }

    private static boolean govnoshevanie2$moveWaterDismountAboveHull(ServerPlayer player, AbstractBoat boat,
            ServerLevel level) {
        AABB hull = boat.getBoundingBox();
        Vec3 current = player.position();
        if (Math.abs(current.x - boat.getX()) > 1.0E-4
                || Math.abs(current.z - boat.getZ()) > 1.0E-4
                || current.y > hull.maxY + HULL_CLEARANCE) {
            return false;
        }

        Vec3 target = new Vec3(boat.getX(), hull.maxY + HULL_CLEARANCE, boat.getZ());
        BlockPos feet = BlockPos.containing(target);
        if (level.isOutsideBuildHeight(feet)) return false;

        AABB targetBox = player.getBoundingBox().move(target.x - current.x, target.y - current.y, target.z - current.z);
        BlockPos min = BlockPos.containing(targetBox.minX, targetBox.minY, targetBox.minZ);
        BlockPos max = BlockPos.containing(targetBox.maxX, targetBox.maxY, targetBox.maxZ);
        if (!level.hasChunksAt(min, max) || !level.noCollision(player, targetBox)) return false;

        player.setPos(target.x, target.y, target.z);
        player.fallDistance = 0.0F;
        return true;
    }
}
