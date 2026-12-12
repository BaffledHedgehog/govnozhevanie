package dev.govnoshevanie2;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Remembers a real upward crossing through a generated Nether roof hole. */
public final class NetherRoofAccess {
    // 0 = none, 1 = on the earned trip, 2 = waiting for a portal-validated Nether return.
    private static final AttachmentType<Integer> ROOF_TRIP = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nether_roof_trip"), com.mojang.serialization.Codec.INT);
    // Durable proof that this player physically crossed a generated shaft. A portal
    // arrival still has to match a successful, persisted portal route to the roof.
    private static final AttachmentType<Boolean> ROOF_EARNED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nether_roof_earned"), com.mojang.serialization.Codec.BOOL);
    private static final Map<UUID, Previous> PREVIOUS = new HashMap<>();

    private NetherRoofAccess() {}

    public static void initialize() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            PREVIOUS.remove(handler.player.getUUID());
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            PREVIOUS.remove(oldPlayer.getUUID());
            data(newPlayer).removeAttached(ROOF_TRIP);
            data(newPlayer).removeAttached(ROOF_EARNED);
        });
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> {
            UUID id = player.getUUID();
            PREVIOUS.remove(id);
            int trip = data(player).getAttachedOrElse(ROOF_TRIP, 0);
            boolean portalTransition = player.getPortalCooldown() > 0 && nearNetherPortal((ServerLevel) destination, player);
            if (origin.dimension() == Level.NETHER && trip == 1) {
                if (portalTransition) data(player).setAttached(ROOF_TRIP, 2);
                else data(player).removeAttached(ROOF_TRIP);
            } else if (destination.dimension() == Level.NETHER && trip == 2) {
                boolean knownRoofRoute = NetherPortalLinks.knownRoofReturn(player, origin);
                if ((portalTransition || knownRoofRoute)
                        && Math.max(player.getY(),player.getRootVehicle().getY())>=128) data(player).setAttached(ROOF_TRIP, 1);
                else data(player).removeAttached(ROOF_TRIP);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            PREVIOUS.clear();
        });
    }

    /** Samples one player movement segment and returns whether this player earned roof access. */
    public static boolean allow(ServerPlayer player) {
        UUID id = player.getUUID();
        int trip = data(player).getAttachedOrElse(ROOF_TRIP, 0);
        if (!(player.level() instanceof ServerLevel level) || level.dimension() != Level.NETHER) {
            PREVIOUS.remove(id);
            if (trip == 1) data(player).removeAttached(ROOF_TRIP);
            return false;
        }

        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        if (trip == 2) {
            data(player).removeAttached(ROOF_TRIP);
            trip = 0;
        }
        if (trip != 0 && Math.max(y, player.getRootVehicle().getY()) < 128.0) {
            data(player).removeAttached(ROOF_TRIP);
            trip = 0;
        }

        Previous previous = PREVIOUS.put(id, new Previous(level, x, y, z));
        if (trip == 0 && previous != null && previous.level == level && previous.y < 128.0 && y >= 128.0) {
            double entryY=Math.max(previous.y,NetherRoofHoleRules.SHAFT_MIN_Y);
            double entry=(entryY-previous.y)/(y-previous.y),exit=(128.0-previous.y)/(y-previous.y);
            int entryX=(int)Math.floor(previous.x+(x-previous.x)*entry);
            int entryZ=(int)Math.floor(previous.z+(z-previous.z)*entry);
            int exitX=(int)Math.floor(previous.x+(x-previous.x)*exit);
            int exitZ=(int)Math.floor(previous.z+(z-previous.z)*exit);
            if(entryX==exitX && entryZ==exitZ && NetherRoofHoles.isHole(level,exitX,exitZ)){
                trip=1;data(player).setAttached(ROOF_TRIP,trip);data(player).setAttached(ROOF_EARNED,true);
            }
        }

        return trip == 1 && Math.max(y, player.getRootVehicle().getY()) >= 128.0;
    }

    /** Server teleports are discontinuities, not a physical traversal of the shaft. */
    public static void teleported(ServerPlayer player) { PREVIOUS.remove(player.getUUID()); }

    /** Grants access before the next safety tick after a native portal transition. */
    static void portalArrived(ServerPlayer player, NetherPortalLinks.Endpoint destination, boolean legacyRouteMatch) {
        if (!destination.position().dimension().equals(Level.NETHER)
                || destination.position().pos().getY() < 128) return;
        int trip = data(player).getAttachedOrElse(ROOF_TRIP, 0);
        boolean earned = data(player).getAttachedOrElse(ROOF_EARNED, false) || trip == 2
                || (legacyRouteMatch && trip == 1);
        if (earned) {
            data(player).setAttached(ROOF_EARNED, true);
            data(player).setAttached(ROOF_TRIP, 1);
            PREVIOUS.remove(player.getUUID());
        }
    }

    /** Captures old earned roof state before the native level-change event can clear it. */
    static void portalDeparture(ServerPlayer player, NetherPortalLinks.Endpoint source) {
        if (!source.position().dimension().equals(Level.NETHER)
                || source.position().pos().getY() < 128) return;
        if (data(player).getAttachedOrElse(ROOF_EARNED, false)
                || data(player).getAttachedOrElse(ROOF_TRIP, 0) == 1) {
            data(player).setAttached(ROOF_EARNED, true);
        }
    }

    private static AttachmentTarget data(ServerPlayer player) { return (AttachmentTarget) player; }

    private record Previous(ServerLevel level, double x, double y, double z) {}

    private static boolean nearNetherPortal(ServerLevel level, ServerPlayer player) {
        BlockPos center = player.blockPosition();
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    var pos=center.offset(dx,dy,dz);
                    if (level.hasChunkAt(pos) && level.getBlockState(pos).is(Blocks.NETHER_PORTAL)) return true;
                }
            }
        }
        return false;
    }
}
