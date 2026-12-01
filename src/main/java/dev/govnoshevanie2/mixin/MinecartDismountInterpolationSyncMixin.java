package dev.govnoshevanie2.mixin;

import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.NewMinecartBehavior;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.ArrayList;

/** Recreates an experimental minecart for the exiting rider to clear queued client interpolation steps. */
@Mixin(LivingEntity.class)
public abstract class MinecartDismountInterpolationSyncMixin {
    @Inject(method = "dismountVehicle(Lnet/minecraft/world/entity/Entity;)V", at = @At("TAIL"))
    private void govnoshevanie2$resetMinecartInterpolation(Entity vehicle, CallbackInfo ci) {
        LivingEntity passenger = (LivingEntity) (Object) this;
        if (!(vehicle instanceof AbstractMinecart cart)
                || !(cart.getBehavior() instanceof NewMinecartBehavior)
                || !(passenger instanceof ServerPlayer player)
                || cart.isRemoved()
                || player.isRemoved()
                || player.getVehicle() != null) {
            return;
        }

        // ClientboundMoveMinecartPacket appends steps; there is no packet to clear its queue.
        // Recreate only this player's client entity so stale pre-dismount steps cannot rewind it.
        List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
        packets.add(new ClientboundSetPassengersPacket(cart));
        packets.add(new ClientboundRemoveEntitiesPacket(new int[] {cart.getId()}));
        packets.add(new ClientboundAddEntityPacket(cart.getId(), cart.getUUID(),
                cart.getX(), cart.getY(), cart.getZ(), cart.getXRot(), cart.getYRot(),
                cart.getType(), 0, cart.getDeltaMovement(), cart.getYHeadRot()));
        List<net.minecraft.network.syncher.SynchedEntityData.DataValue<?>> data =
                cart.getEntityData().getNonDefaultValues();
        if (data != null && !data.isEmpty()) packets.add(new ClientboundSetEntityDataPacket(cart.getId(), data));
        player.connection.send(new ClientboundBundlePacket(packets));
    }
}
