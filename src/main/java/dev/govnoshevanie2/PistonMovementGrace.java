package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Short Grim exemption granted only when vanilla moves a player with a piston. */
public final class PistonMovementGrace {
    private static final long GRACE_NANOS = 750_000_000L;
    private static final ConcurrentMap<UUID, Long> DEADLINES = new ConcurrentHashMap<>();

    private PistonMovementGrace() { }

    public static void initialize() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> DEADLINES.remove(handler.player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> DEADLINES.clear());
    }

    public static void grant(ServerPlayer player) {
        DEADLINES.put(player.getUUID(), System.nanoTime() + GRACE_NANOS);
    }

    public static boolean exempts(UUID id) {
        Long deadline = DEADLINES.get(id);
        if (deadline == null) return false;
        if (System.nanoTime() < deadline) return true;
        DEADLINES.remove(id, deadline);
        return false;
    }
}
