package dev.govnoshevanie2.mixin;

import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/** Re-sends the authoritative hull position to a dismounting client before its player position correction. */
@Mixin(Entity.class)
public abstract class BoatDismountSyncMixin {
    @Inject(method = "removePassenger", at = @At("TAIL"))
    private void govnoshevanie2$syncBoatToDismountingPlayer(Entity passenger, CallbackInfo ci) {
        Entity vehicle = (Entity) (Object) this;
        if (!(vehicle instanceof AbstractBoat boat)
                || !(passenger instanceof ServerPlayer player)
                || !(boat.level() instanceof ServerLevel)
                || boat.isRemoved()) {
            return;
        }

        player.connection.send(new ClientboundSetPassengersPacket(boat));
        player.connection.send(ClientboundTeleportEntityPacket.teleport(
                boat.getId(), PositionMoveRotation.of(boat), Set.<Relative>of(), boat.onGround()));
    }
}
