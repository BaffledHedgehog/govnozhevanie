package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.IdentityHashMap;
import java.util.HashMap;

/** Bounded chunk-ticket ownership for active living-drill ore patches. */
public final class LivingDrillChunks {
    private static final int TICK_BUDGET = 4;
    private static final int TICKET_RADIUS = 2;
    private static final long DISCOVERY_LEASE_TICKS = 100;
    private static TicketType TICKET;
    private static final IdentityHashMap<ServerLevel, Manager> LEVELS = new IdentityHashMap<>();

    private LivingDrillChunks() {}

    public static void initialize() {
        TICKET = Registry.register(BuiltInRegistries.TICKET_TYPE,
                Govnoshevanie2.id("living_drill_patch"), new TicketType(TicketType.NO_TIMEOUT, TicketType.FORCED.flags()));
        ServerLevelEvents.LOAD.register((server, level) -> LEVELS.put(level, new Manager(level)));
        ServerLevelEvents.UNLOAD.register((server, level) -> LEVELS.remove(level));
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            Manager manager = LEVELS.get(level);
            if (manager != null) manager.validateOwners(chunk);
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            Manager manager = LEVELS.get(level);
            if (manager != null) manager.tick();
        });
    }

    /** Requests a short-lived load for a missing frontier chunk. This is never persisted. */
    public static void request(ServerLevel level, long owner, int chunkX, int chunkZ) {
        Manager manager = LEVELS.get(level);
        if (manager != null) manager.request(owner, ChunkPos.pack(chunkX, chunkZ));
    }

    /** Makes a fully validated natural patch durable and keeps all observed chunks available. */
    public static boolean activate(ServerLevel level, long owner, LongOpenHashSet observedChunks) {
        Manager manager = LEVELS.get(level);
        return manager != null && manager.activate(owner, observedChunks);
    }

    /** Releases a drill's persisted patch ownership when it becomes inactive or is removed. */
    public static void deactivate(ServerLevel level, long owner) {
        Manager manager = LEVELS.get(level);
        if (manager != null) manager.deactivate(owner);
    }

    static boolean ownsChunkForProbe(ServerLevel level, long owner, long chunk) {
        Manager manager = LEVELS.get(level);
        var owned = manager == null ? null : manager.data.owners.get(owner);
        return owned != null && owned.contains(chunk);
    }

    static boolean hasTicketForProbe(ServerLevel level, long chunk) {
        Manager manager = LEVELS.get(level);
        return manager != null && manager.installed.contains(chunk);
    }

    static boolean hasDiscoveryLeaseForProbe(ServerLevel level, long owner, long chunk) {
        Manager manager = LEVELS.get(level);
        return manager != null && manager.leases.containsKey(new LeaseKey(owner, chunk));
    }

    private record OwnedPatch(long owner, List<Long> chunks) {
        static final Codec<OwnedPatch> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("owner").forGetter(OwnedPatch::owner),
                Codec.LONG.listOf().fieldOf("chunks").forGetter(OwnedPatch::chunks)
        ).apply(i, OwnedPatch::new));
    }

    private static final class DrillChunkData extends SavedData {
        static final Codec<DrillChunkData> CODEC = RecordCodecBuilder.create(i -> i.group(
                OwnedPatch.CODEC.listOf().optionalFieldOf("patches", List.of()).forGetter(data -> {
                    var patches = new ArrayList<OwnedPatch>(data.owners.size());
                    for (var entry : data.owners.long2ObjectEntrySet())
                        patches.add(new OwnedPatch(entry.getLongKey(), new ArrayList<>(entry.getValue())));
                    return patches;
                })
        ).apply(i, DrillChunkData::new));
        static final SavedDataType<DrillChunkData> TYPE = new SavedDataType<>(
                Govnoshevanie2.id("living_drill_chunks"), DrillChunkData::new, CODEC, DataFixTypes.LEVEL);

        final Long2ObjectOpenHashMap<LongOpenHashSet> owners = new Long2ObjectOpenHashMap<>();

        private DrillChunkData() {}
        private DrillChunkData(List<OwnedPatch> patches) {
            for (var patch : patches) {
                var chunks = new LongOpenHashSet(patch.chunks());
                if (!chunks.isEmpty()) owners.put(patch.owner(), chunks);
            }
        }
    }

    private record Lease(long owner, long chunk, long expiry) implements Comparable<Lease> {
        @Override public int compareTo(Lease other) { return Long.compare(expiry, other.expiry); }
    }
    private record LeaseKey(long owner, long chunk) {}

    static final class Manager {
        private final ServerLevel level;
        private final DrillChunkData data;
        private final Long2IntOpenHashMap durableCounts = new Long2IntOpenHashMap();
        private final Long2IntOpenHashMap leaseCounts = new Long2IntOpenHashMap();
        private final Long2ObjectOpenHashMap<LongOpenHashSet> ownersByChunk = new Long2ObjectOpenHashMap<>();
        private final Long2ObjectOpenHashMap<LongOpenHashSet> leasesByOwner = new Long2ObjectOpenHashMap<>();
        private final HashMap<LeaseKey, Long> leases = new HashMap<>();
        private final PriorityQueue<Lease> expirations = new PriorityQueue<>();
        private final LongLinkedOpenHashSet additions = new LongLinkedOpenHashSet();
        private final LongLinkedOpenHashSet removals = new LongLinkedOpenHashSet();
        private final LongOpenHashSet installed = new LongOpenHashSet();

        Manager(ServerLevel level) {
            this.level = level;
            data = level.getDataStorage().computeIfAbsent(DrillChunkData.TYPE);
            durableCounts.defaultReturnValue(0);
            leaseCounts.defaultReturnValue(0);
            for (var entry : data.owners.long2ObjectEntrySet()) {
                indexOwner(entry.getLongKey());
                for (long chunk : entry.getValue()) changeCount(durableCounts, chunk, 1);
            }
            for (long chunk : durableCounts.keySet()) additions.add(chunk);
        }

        boolean activate(long owner, LongOpenHashSet observedChunks) {
            var next = new LongOpenHashSet(observedChunks);
            var drillPos = net.minecraft.core.BlockPos.of(owner);
            next.add(ChunkPos.pack(drillPos.getX() >> 4, drillPos.getZ() >> 4));

            var previous = data.owners.get(owner);
            if (previous != null && previous.equals(next)) {
                releaseLeases(owner);
                return true;
            }
            if (previous != null) for (long chunk : previous) changeCount(durableCounts, chunk, -1);
            data.owners.put(owner, next);
            if (previous == null) indexOwner(owner);
            for (long chunk : next) changeCount(durableCounts, chunk, 1);
            data.setDirty();
            reconcile(previous, next);
            releaseLeases(owner);
            return true;
        }

        void deactivate(long owner) {
            var previous = data.owners.remove(owner);
            if (previous != null) {
                unindexOwner(owner);
                for (long chunk : previous) changeCount(durableCounts, chunk, -1);
                data.setDirty();
                reconcile(previous, null);
            }
            releaseLeases(owner);
        }

        void request(long owner, long chunk) {
            if (level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)) != null
                    || leases.containsKey(new LeaseKey(owner, chunk))) return;
            long expiry = level.getGameTime() + DISCOVERY_LEASE_TICKS;
            leases.put(new LeaseKey(owner, chunk), expiry);
            expirations.add(new Lease(owner, chunk, expiry));
            leasesByOwner.computeIfAbsent(owner, ignored -> new LongOpenHashSet()).add(chunk);
            changeCount(leaseCounts, chunk, 1);
            queueAdd(chunk);
        }

        void validateOwners(LevelChunk chunk) {
            var stale = new LongOpenHashSet();
            var owners = ownersByChunk.get(chunk.getPos().pack());
            if (owners == null) return;
            for (long owner : owners) {
                var pos = net.minecraft.core.BlockPos.of(owner);
                if (!(chunk.getBlockEntity(pos) instanceof LivingDrillBlockEntity)) stale.add(owner);
            }
            for (long owner : stale) deactivate(owner);
        }

        private void reconcile(LongOpenHashSet oldSet, LongOpenHashSet newSet) {
            var changed = new LongOpenHashSet();
            if (oldSet != null) changed.addAll(oldSet);
            if (newSet != null) changed.addAll(newSet);
            for (long chunk : changed) {
                if (durableCounts.get(chunk) > 0 || leaseCounts.get(chunk) > 0) queueAdd(chunk);
                else queueRemove(chunk);
            }
        }

        private void queueAdd(long chunk) {
            removals.remove(chunk);
            if (!installed.contains(chunk)) additions.add(chunk);
        }

        private void queueRemove(long chunk) {
            additions.remove(chunk);
            if (installed.contains(chunk)) removals.add(chunk);
        }

        private void expireLease(long owner, long chunk, long expiry) {
            var key = new LeaseKey(owner, chunk);
            if (!java.util.Objects.equals(leases.remove(key), expiry)) return;
            removeLeaseOwnerIndex(owner, chunk);
            changeCount(leaseCounts, chunk, -1);
            if (durableCounts.get(chunk) == 0 && leaseCounts.get(chunk) == 0) queueRemove(chunk);
        }

        private void releaseLeases(long owner) {
            var owned = leasesByOwner.remove(owner);
            if (owned == null) return;
            for (long chunk : owned) {
                Long expiry = leases.remove(new LeaseKey(owner, chunk));
                if (expiry == null) continue;
                expirations.remove(new Lease(owner, chunk, expiry));
                changeCount(leaseCounts, chunk, -1);
                if (durableCounts.get(chunk) == 0 && leaseCounts.get(chunk) == 0) queueRemove(chunk);
            }
        }

        private void indexOwner(long owner) {
            var pos = net.minecraft.core.BlockPos.of(owner);
            long key = ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4);
            ownersByChunk.computeIfAbsent(key, ignored -> new LongOpenHashSet()).add(owner);
        }

        private void unindexOwner(long owner) {
            var pos = net.minecraft.core.BlockPos.of(owner);
            long key = ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4);
            var owners = ownersByChunk.get(key);
            if (owners != null && owners.remove(owner) && owners.isEmpty()) ownersByChunk.remove(key);
        }

        private void removeLeaseOwnerIndex(long owner, long chunk) {
            var owned = leasesByOwner.get(owner);
            if (owned != null && owned.remove(chunk) && owned.isEmpty()) leasesByOwner.remove(owner);
        }

        private static void changeCount(Long2IntOpenHashMap counts, long key, int delta) {
            int next = counts.get(key) + delta;
            if (next <= 0) counts.remove(key); else counts.put(key, next);
        }

        void tick() {
            long now = level.getGameTime();
            for (int i = 0; i < TICK_BUDGET && !expirations.isEmpty() && expirations.peek().expiry() <= now; i++) {
                var lease = expirations.poll();
                expireLease(lease.owner(), lease.chunk(), lease.expiry());
            }
            for (int i = 0; i < TICK_BUDGET && !removals.isEmpty(); i++) {
                long chunk = removals.removeFirstLong();
                if (durableCounts.get(chunk) > 0 || leaseCounts.get(chunk) > 0) continue;
                level.getChunkSource().removeTicketWithRadius(TICKET, ChunkPos.unpack(chunk), TICKET_RADIUS);
                installed.remove(chunk);
            }
            for (int i = 0; i < TICK_BUDGET && !additions.isEmpty(); i++) {
                long chunk = additions.removeFirstLong();
                if (durableCounts.get(chunk) == 0 && leaseCounts.get(chunk) == 0) continue;
                if (installed.add(chunk))
                    level.getChunkSource().addTicketWithRadius(TICKET, ChunkPos.unpack(chunk), TICKET_RADIUS);
            }
        }
    }
}
