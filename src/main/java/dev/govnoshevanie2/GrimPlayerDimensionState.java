package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.GrimPlatformWorldNameAccess;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Publishes each player's current dimension for Grim's asynchronous resync callbacks. */
public final class GrimPlayerDimensionState {
    public interface GrimPlayerIdentity { UUID govnoshevanie2$uuid(); }
    private static final ConcurrentMap<UUID, String> DIMENSIONS = new ConcurrentHashMap<>();

    private GrimPlayerDimensionState() { }

    public static void initialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> update(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> DIMENSIONS.remove(handler.player.getUUID()));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> update(player));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, player, alive) -> update(player));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> DIMENSIONS.clear());
    }

    public static boolean matches(UUID player, String capturedDimension) {
        return capturedDimension != null && capturedDimension.equals(DIMENSIONS.get(player));
    }

    public static boolean isCurrentWorld(Object grimPlayer, Object capturedWorld) {
        if (!(grimPlayer instanceof GrimPlayerIdentity identity)
                || !(capturedWorld instanceof GrimPlatformWorldNameAccess worldAccess)) return false;
        return matches(identity.govnoshevanie2$uuid(), worldAccess.govnoshevanie2$worldName());
    }

    private static void update(ServerPlayer player) {
        DIMENSIONS.put(player.getUUID(), player.level().dimension().identifier().toString());
    }
}
