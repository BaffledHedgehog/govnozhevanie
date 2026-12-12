package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Incrementally searches safe Nether landings and rescues roof players when one is found. */
public final class NetherRoofSafety {
    private static final int COLUMNS_PER_TICK = 8;
    private static final TicketType CHUNK_TICKET = Registry.register(BuiltInRegistries.TICKET_TYPE,
            Govnoshevanie2.id("nether_roof_rescue"), new TicketType(TicketType.NO_TIMEOUT, TicketType.FLAG_LOADING));
    private static final Map<UUID, Search> SEARCHES = new HashMap<>();
    private static final Map<ServerLevel, Map<Long, Integer>> TICKET_USERS = new IdentityHashMap<>();

    private NetherRoofSafety() {}

    public static void initialize() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> clear(handler.player.getUUID()));
        ServerLevelEvents.UNLOAD.register((server, level) -> clearLevel(level));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> clearAll());
    }

    /** Call from a server player tick hook. Searches a fixed number of columns per tick. */
    public static void check(ServerPlayer player) {
        if (!player.isAlive()) {
            clear(player.getUUID());
            return;
        }
        if (NetherRoofAccess.allow(player)) {
            clear(player.getUUID());
            return;
        }
        if (!(player.level() instanceof ServerLevel level) || level.dimension() != Level.NETHER
                // Boat seats can put a rider's feet just below 128 while the hull is on the roof.
                || Math.max(player.getY(), player.getRootVehicle().getY()) < 128.0) {
            clear(player.getUUID());
            return;
        }

        UUID id = player.getUUID();
        Search search = SEARCHES.get(id);
        if (search == null || search.level != level) {
            clear(id);
            search = new Search(level, player.blockPosition().getX(), player.blockPosition().getZ());
            SEARCHES.put(id, search);
        }

        if (search.pendingChunk != Long.MIN_VALUE) {
            ChunkPos pending = ChunkPos.unpack(search.pendingChunk);
            if (level.getChunkSource().getChunkNow(pending.x(), pending.z()) == null) return;
            release(level, search.pendingChunk);
            search.pendingChunk = Long.MIN_VALUE;
        }

        for (int checked = 0; checked < COLUMNS_PER_TICK; checked++) {
            int x = search.originX + search.dx;
            int z = search.originZ + search.dz;
            if (!level.getWorldBorder().isWithinBounds(new net.minecraft.core.BlockPos(x, 126, z))) {
                search.advance();
                continue;
            }
            long chunk = ChunkPos.pack(x >> 4, z >> 4);
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                acquire(level, chunk);
                search.pendingChunk = chunk;
                return;
            }
            var landing = SafeLanding.findInColumnBelowRoof(level, x, z);
            if (landing.isPresent()) {
                Vec3 destination = landing.get();
                player.stopRiding();
                if (player.teleportTo(level, destination.x, destination.y, destination.z,
                        java.util.Set.of(), player.getYRot(), player.getXRot(), true)) {
                    player.fallDistance = 0.0F;
                }
                clear(id);
                return;
            }
            search.advance();
        }
    }

    private static void acquire(ServerLevel level, long chunk) {
        Map<Long, Integer> users = TICKET_USERS.computeIfAbsent(level, ignored -> new HashMap<>());
        int count = users.getOrDefault(chunk, 0);
        users.put(chunk, count + 1);
        if (count == 0) level.getChunkSource().addTicketWithRadius(CHUNK_TICKET, ChunkPos.unpack(chunk), 0);
    }

    private static void release(ServerLevel level, long chunk) {
        Map<Long, Integer> users = TICKET_USERS.get(level);
        if (users == null) return;
        Integer count = users.get(chunk);
        if (count == null) return;
        if (count > 1) users.put(chunk, count - 1);
        else {
            users.remove(chunk);
            level.getChunkSource().removeTicketWithRadius(CHUNK_TICKET, ChunkPos.unpack(chunk), 0);
        }
        if (users.isEmpty()) TICKET_USERS.remove(level);
    }

    private static void clear(UUID id) {
        Search search = SEARCHES.remove(id);
        if (search != null && search.pendingChunk != Long.MIN_VALUE) release(search.level, search.pendingChunk);
    }

    private static void clearLevel(ServerLevel level) {
        Iterator<Map.Entry<UUID, Search>> entries = SEARCHES.entrySet().iterator();
        while (entries.hasNext()) {
            Search search = entries.next().getValue();
            if (search.level == level) {
                if (search.pendingChunk != Long.MIN_VALUE) release(level, search.pendingChunk);
                entries.remove();
            }
        }
    }

    private static void clearAll() {
        for (Search search : SEARCHES.values()) {
            if (search.pendingChunk != Long.MIN_VALUE) release(search.level, search.pendingChunk);
        }
        SEARCHES.clear();
    }

    private static final class Search {
        final ServerLevel level;
        final int originX, originZ;
        int radius;
        int edgeIndex;
        int dx, dz;
        long pendingChunk = Long.MIN_VALUE;

        Search(ServerLevel level, int originX, int originZ) {
            this.level = level;
            this.originX = originX;
            this.originZ = originZ;
        }

        void advance() {
            if (radius == 0) {
                radius = 1;
                edgeIndex = 0;
            } else {
                edgeIndex++;
                if (edgeIndex >= radius * 8) {
                    radius++;
                    edgeIndex = 0;
                }
            }
            int i = edgeIndex;
            if (i < radius * 2 + 1) {
                dx = -radius + i;
                dz = -radius;
            } else if ((i -= radius * 2 + 1) < radius * 2) {
                dx = radius;
                dz = -radius + 1 + i;
            } else if ((i -= radius * 2) < radius * 2) {
                dx = radius - 1 - i;
                dz = radius;
            } else {
                i -= radius * 2;
                dx = -radius;
                dz = radius - 1 - i;
            }
        }
    }
}
