package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Recreates missing visual corpse handles only when their destination chunks are already loaded. */
public final class CorpseRecovery {
    private static final Logger LOG = LoggerFactory.getLogger("Govnoshevanie2/CorpseRecovery");
    private static final int START_DELAY_TICKS = 2;
    private static final int RECOVERIES_PER_TICK = 4;

    private static final Map<UUID, CorpseStore.Metadata> METADATA = new HashMap<>();
    private static final Map<UUID, CorpseStore.Metadata> LATEST_BY_OWNER = new HashMap<>();
    private static final Map<Identifier, Map<Long, Set<UUID>>> BY_CHUNK = new HashMap<>();
    private static final PriorityQueue<Task> QUEUE = new PriorityQueue<>(
            Comparator.comparingLong(Task::dueTick).thenComparing(task -> task.key.id()));
    private static final Set<TaskKey> QUEUED = new HashSet<>();
    private static long tick;
    private static MinecraftServer activeServer;
    private static boolean indexReady;

    private CorpseRecovery() {}

    public static void initialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(CorpseRecovery::loadIndex);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> clear());
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            Set<UUID> ids = idsAt(level.dimension().identifier(), chunk.getPos().pack());
            if (ids == null) return;
            for (UUID id : List.copyOf(ids)) enqueue(id, level.dimension().identifier(), chunk.getPos().pack());
        });
        ServerTickEvents.END_SERVER_TICK.register(CorpseRecovery::tick);
    }

    /** Updates the metadata-only index after a corpse is created or moved. */
    public static void add(CorpseStore.Entry entry) {
        MetadataLocation next = location(entry);
        CorpseStore.Metadata current = metadata(entry);
        CorpseStore.Metadata previous = METADATA.put(entry.id(), current);
        if (previous != null) {
            unindex(previous);
            if (!previous.owner().equals(current.owner())) {
                var previousLatest = LATEST_BY_OWNER.get(previous.owner());
                if (previous.id().equals(previousLatest == null ? null : previousLatest.id()))
                    refreshLatest(previous.owner());
            }
        }
        index(entry.id(), next);
        if (previous != null && !previous.owner().equals(current.owner())) {
            var previousLatest = LATEST_BY_OWNER.get(previous.owner());
            if (previous.id().equals(previousLatest == null ? null : previousLatest.id())) refreshLatest(previous.owner());
        }
        var latest = LATEST_BY_OWNER.get(current.owner());
        if (latest == null || latest.id().equals(current.id()) || newer(current, latest))
            LATEST_BY_OWNER.put(current.owner(), current);
        MinecraftServer server = activeServer;
        if (server != null) {
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, next.dimension));
            if (level != null && loaded(level, next.chunk)) enqueue(entry.id(), next.dimension, next.chunk);
        }
    }

    /** Removes a claimed corpse from the index; pending tasks become harmless stale queue entries. */
    public static void remove(UUID id) {
        CorpseStore.Metadata previous = METADATA.remove(id);
        if (previous != null) {
            unindex(previous);
            var latest = LATEST_BY_OWNER.get(previous.owner());
            if (previous.id().equals(latest == null ? null : latest.id())) refreshLatest(previous.owner());
        }
    }

    /** Latest unclaimed corpse from the metadata-only index; no corpse file is opened. */
    public static CorpseStore.Metadata latestUnclaimed(UUID owner) { return LATEST_BY_OWNER.get(owner); }

    public static boolean indexReady() { return indexReady; }

    /** Bounded UUID suggestions from the metadata index. */
    public static List<String> suggestCorpseIds(String prefix) {
        String normalized = prefix.toLowerCase(Locale.ROOT);
        TreeSet<String> suggestions = new TreeSet<>();
        for (UUID id : METADATA.keySet()) {
            String value = id.toString();
            if (!value.startsWith(normalized)) continue;
            suggestions.add(value);
            if (suggestions.size() > 100) suggestions.pollLast();
        }
        return List.copyOf(suggestions);
    }

    private static void loadIndex(MinecraftServer server) {
        clear();
        activeServer = server;
        try {
            for (CorpseStore.Metadata metadata : PlayerCorpses.database().list()) {
                METADATA.put(metadata.id(), metadata);
                index(metadata.id(), location(metadata));
                rememberLatest(metadata);
            }
            indexReady = true;
        } catch (IOException failure) {
            LOG.error("Cannot load corpse recovery index", failure);
            return;
        }

        // Iterate corpse metadata once, then inspect only each corpse's current chunk without loading it.
        for (Map.Entry<UUID, CorpseStore.Metadata> entry : METADATA.entrySet()) {
            MetadataLocation location = location(entry.getValue());
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, location.dimension));
            if (level != null && loaded(level, location.chunk)) enqueue(entry.getKey(), location.dimension, location.chunk);
        }
    }

    private static void tick(MinecraftServer server) {
        tick++;
        int processed = 0;
        while (processed < RECOVERIES_PER_TICK && !QUEUE.isEmpty() && QUEUE.peek().dueTick <= tick) {
            Task task = QUEUE.remove();
            QUEUED.remove(task.key);
            processed++;
            CorpseStore.Metadata metadata = METADATA.get(task.key.id());
            if (metadata == null) continue;
            MetadataLocation current = location(metadata);
            if (!current.dimension.equals(task.key.dimension()) || current.chunk != task.key.chunk()) continue;
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, task.key.dimension()));
            if (level == null || !loaded(level, task.key.chunk())) continue;
            try {
                PlayerCorpses.recoverHandle(task.key.id(), level);
            } catch (IOException failure) {
                LOG.error("Cannot recover corpse handle {}", task.key.id(), failure);
            }
        }
    }

    private static void enqueue(UUID id, Identifier dimension, long chunk) {
        TaskKey key = new TaskKey(id, dimension, chunk);
        if (QUEUED.add(key)) QUEUE.add(new Task(key, tick + START_DELAY_TICKS));
    }

    private static Set<UUID> idsAt(Identifier dimension, long chunk) {
        Map<Long, Set<UUID>> chunks = BY_CHUNK.get(dimension);
        return chunks == null ? null : chunks.get(chunk);
    }

    private static void index(UUID id, MetadataLocation location) {
        BY_CHUNK.computeIfAbsent(location.dimension, ignored -> new HashMap<>())
                .computeIfAbsent(location.chunk, ignored -> new HashSet<>()).add(id);
    }

    private static void rememberLatest(CorpseStore.Metadata candidate) {
        CorpseStore.Metadata previous = LATEST_BY_OWNER.get(candidate.owner());
        if (previous == null || newer(candidate, previous)) LATEST_BY_OWNER.put(candidate.owner(), candidate);
    }

    private static void refreshLatest(UUID owner) {
        CorpseStore.Metadata latest = null;
        for (CorpseStore.Metadata metadata : METADATA.values()) {
            if (metadata.owner().equals(owner) && (latest == null || newer(metadata, latest))) latest = metadata;
        }
        if (latest == null) LATEST_BY_OWNER.remove(owner);
        else LATEST_BY_OWNER.put(owner, latest);
    }

    private static boolean newer(CorpseStore.Metadata candidate, CorpseStore.Metadata current) {
        int created = Long.compare(candidate.created(), current.created());
        return created > 0 || created == 0 && candidate.id().compareTo(current.id()) > 0;
    }

    private static void unindex(CorpseStore.Metadata metadata) {
        MetadataLocation location = location(metadata);
        Map<Long, Set<UUID>> chunks = BY_CHUNK.get(location.dimension);
        if (chunks == null) return;
        Set<UUID> ids = chunks.get(location.chunk);
        if (ids == null) return;
        ids.remove(metadata.id());
        if (ids.isEmpty()) chunks.remove(location.chunk);
        if (chunks.isEmpty()) BY_CHUNK.remove(location.dimension);
    }

    private static MetadataLocation location(CorpseStore.Entry entry) {
        return new MetadataLocation(entry.dimension(), chunk(entry.position()));
    }

    private static MetadataLocation location(CorpseStore.Metadata metadata) {
        return new MetadataLocation(metadata.dimension(), chunk(metadata.position()));
    }

    private static long chunk(net.minecraft.world.phys.Vec3 position) {
        BlockPos block = BlockPos.containing(position);
        return ChunkPos.pack(block.getX() >> 4, block.getZ() >> 4);
    }

    private static CorpseStore.Metadata metadata(CorpseStore.Entry entry) {
        return new CorpseStore.Metadata(entry.id(), entry.owner(), entry.ownerName(), entry.dimension(),
                entry.position(), entry.created(), entry.experience(), entry.safety());
    }

    private static boolean loaded(ServerLevel level, long chunk) {
        return level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)) != null;
    }

    private static void clear() {
        METADATA.clear();
        LATEST_BY_OWNER.clear();
        BY_CHUNK.clear();
        QUEUE.clear();
        QUEUED.clear();
        activeServer = null;
        indexReady = false;
        tick = 0;
    }

    private record MetadataLocation(Identifier dimension, long chunk) {}
    private record TaskKey(UUID id, Identifier dimension, long chunk) {}
    private record Task(TaskKey key, long dueTick) {}
}
