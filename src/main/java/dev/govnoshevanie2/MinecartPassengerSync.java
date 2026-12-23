package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundMoveMinecartPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.NewMinecartBehavior;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;

/** Use native absolute packets when a rider can outrun the client's three-tick cart interpolation. */
public final class MinecartPassengerSync {
    private static final double FAST_SPEED_SQUARED = 8.0 * 8.0;
    private static final Map<ServerPlayer, AbstractMinecart> ABSOLUTE = new IdentityHashMap<>();
    private MinecartPassengerSync() {}

    public static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var player : server.getPlayerList().getPlayers()) {
                if (player.getVehicle() instanceof AbstractMinecart cart
                        && cart.getBehavior() instanceof NewMinecartBehavior && !cart.isRemoved()) {
                    // Retain this mode until dismount: the client can still be frozen after the server cart stops.
                    if (ABSOLUTE.get(player) == cart) {
                        player.connection.send(new ClientboundBundlePacket(java.util.List.of(
                                new ClientboundSetEntityMotionPacket(cart), ClientboundEntityPositionSyncPacket.of(cart))));
                    } else if (cart.getDeltaMovement().lengthSqr() >= FAST_SPEED_SQUARED) {
                        ABSOLUTE.put(player, cart);
                        resetInterpolation(player, cart);
                    } else ABSOLUTE.remove(player);
                } else ABSOLUTE.remove(player);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> ABSOLUTE.remove(handler.player));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ABSOLUTE.clear());
    }

    /** A vanilla cart packet only appends steps, even when its client chunk no longer ticks. */
    public static Packet<?> forPlayer(ServerPlayer player, ClientboundMoveMinecartPacket packet) {
        var cart = ABSOLUTE.get(player);
        return cart != null && player.getVehicle() == cart && packet.entityId() == cart.getId()
                ? ClientboundEntityPositionSyncPacket.of(cart) : packet;
    }

    private static void resetInterpolation(ServerPlayer player, AbstractMinecart cart) {
        // Remove/add clears both native step lists exactly once. Reattach the same IDs in one bundle;
        // the authoritative cart, passengers, inventory and momentum are unchanged.
        var packets = new ArrayList<Packet<? super ClientGamePacketListener>>();
        packets.add(new ClientboundRemoveEntitiesPacket(cart.getId()));
        packets.add(new ClientboundAddEntityPacket(cart.getId(), cart.getUUID(), cart.getX(), cart.getY(), cart.getZ(),
                cart.getXRot(), cart.getYRot(), cart.getType(), 0, cart.getDeltaMovement(), cart.getYHeadRot()));
        var values = cart.getEntityData().getNonDefaultValues();
        if (values != null && !values.isEmpty()) packets.add(new ClientboundSetEntityDataPacket(cart.getId(), values));
        packets.add(new ClientboundSetPassengersPacket(cart));
        packets.add(ClientboundEntityPositionSyncPacket.of(cart));
        player.connection.send(new ClientboundBundlePacket(packets));
    }
}
