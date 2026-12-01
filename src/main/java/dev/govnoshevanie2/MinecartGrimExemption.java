package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Shared optional Grim gate for native minecarts and server-driven chestplate acceleration. */
public final class MinecartGrimExemption {
    private static final Set<UUID> RIDING = ConcurrentHashMap.newKeySet();

    private MinecartGrimExemption() { }

    public static void initialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> refresh(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> RIDING.remove(handler.player.getUUID()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) refresh(player);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> RIDING.clear());
        PistonMovementGrace.initialize();
    }

    public static void refresh(Entity entity) {
        if (!(entity instanceof ServerPlayer player)) return;
        UUID id = player.getUUID();
        if (player.getVehicle() instanceof AbstractMinecart) RIDING.add(id);
        else RIDING.remove(id);
    }

    public static boolean exempts(Object grimPlayer) {
        return grimPlayer instanceof GrimPlayerIdentity identity
                && (RIDING.contains(identity.govnoshevanie2$uuid())
                || DragonChestplate.isBoosting(identity.govnoshevanie2$uuid())
                || PistonMovementGrace.exempts(identity.govnoshevanie2$uuid()));
    }

    public interface GrimPlayerIdentity {
        UUID govnoshevanie2$uuid();
    }
}
