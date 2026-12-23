package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongConsumer;

/** Persistent rail topology; only edits/load events enqueue work. Never loads a chunk. */
public final class RailwayCharging {
    private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final RailShape[] SHAPES = RailShape.values();
    private static final Map<ServerLevel, Network> LEVELS = new IdentityHashMap<>();
    private static final int GRAPH_BUDGET = 4096, WORLD_BUDGET = 128;
    private static final int DISCOVERED_NODES_PER_TICK = 256;
    private static final int MAX_KNOWN_EMPTY_CHUNKS = 8192;
    private static ThreadPoolExecutor diskWorker;
    private static boolean diskBusy;
    private static boolean closing;
    private static long activeDiskKey = Long.MIN_VALUE;
    private static CompletableFuture<?> diskFuture;
    private record ChunkIndex(long key, int revision, List<Entry> entries) {}
    private RailwayCharging() {}

    record Entry(long pos, int kind, boolean charged) {
        // 0 is a charger, 1..6 are powered-rail shapes, 11 is a solid power relay.
        // Legacy data used 1..10 for every rail type; identity was not recorded.
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("pos").forGetter(Entry::pos),
                Codec.intRange(0, 11).fieldOf("kind").forGetter(Entry::kind),
                Codec.BOOL.fieldOf("charged").forGetter(Entry::charged)).apply(i, Entry::new));
    }
    static final class Data extends SavedData {
        private static final Codec<Data> CURRENT = RecordCodecBuilder.<Data>create(i -> i.group(
                Codec.intRange(2, 2).fieldOf("version").forGetter(d -> 2),
                Entry.CODEC.listOf().fieldOf("nodes").forGetter(d -> List.copyOf(d.nodes.values())),
                Codec.LONG.listOf().optionalFieldOf("pending_chunks", List.of())
                        .forGetter(d -> d.pendingReindexChunks.longStream().boxed().toList()))
                .apply(i, (version, entries, pending) -> new Data(entries, pending)));
        static final Codec<Data> CODEC = Codec.either(CURRENT, Entry.CODEC.listOf()).xmap(
                value -> value.map(data -> data, entries -> new Data(entries, true)), Either::left);
        static final SavedDataType<Data> TYPE = new SavedDataType<>(Govnoshevanie2.id("railway_charging"),
                () -> new Data(List.of()), CODEC, DataFixTypes.LEVEL);
        final Long2ObjectOpenHashMap<Entry> nodes = new Long2ObjectOpenHashMap<>();
        final LongOpenHashSet pendingReindexChunks = new LongOpenHashSet();
        private boolean legacy;
        Data(List<Entry> entries) { this(entries, false); }
        private Data(List<Entry> entries, List<Long> pending) {
            this(entries, false);
            pendingReindexChunks.addAll(pending);
        }
        private Data(List<Entry> entries, boolean legacy) {
            this.legacy = legacy;
            for (var entry : entries) nodes.put(entry.pos, entry);
        }
        /** Old shape-only records cannot prove that a node was a powered rail. */
        LongOpenHashSet migratePoweredRails() {
            if (!legacy) return new LongOpenHashSet(pendingReindexChunks);
            for (var iterator = nodes.values().iterator(); iterator.hasNext();) {
                var entry = iterator.next();
                if (entry.kind > 0 && entry.kind < 11) {
                    pendingReindexChunks.add(chunk(entry.pos));
                    iterator.remove();
                }
            }
            legacy = false;
            setDirty();
            return new LongOpenHashSet(pendingReindexChunks);
        }
    }

    public static void initialize() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            closing = false;
            if (diskWorker == null || diskWorker.isShutdown()) {
                diskWorker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                        new ArrayBlockingQueue<>(1), task -> {
                    var thread = new Thread(task, "gv2-railway-index");
                    thread.setDaemon(true);
                    thread.setPriority(Thread.MIN_PRIORITY);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy());
            }
        });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            // C2ME can publish the chunk after the callback; only retain its coordinates.
            long key = chunk.getPos().pack();
            level.getServer().execute(() -> network(level).queueLoadedChunk(key));
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            long key = chunk.getPos().pack();
            level.getServer().execute(() -> {
                var network = LEVELS.get(level);
                if (network != null) network.chunkUnloaded(key);
            });
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var level : server.getAllLevels()) {
                var network = LEVELS.get(level);
                if (network != null) network.tick();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            closing = true;
            if (diskFuture != null) diskFuture.cancel(true);
            if (diskWorker != null) diskWorker.shutdownNow();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            LEVELS.keySet().removeIf(level -> level.getServer() == server);
            if (diskWorker != null) diskWorker.shutdownNow();
            diskWorker = null;
            diskBusy = false;
            activeDiskKey = Long.MIN_VALUE;
            diskFuture = null;
        });
    }
    private static Network network(ServerLevel level) { return LEVELS.computeIfAbsent(level, Network::new); }
    private static int kind(BlockState state) {
        if (state.is(Content.RAILWAY_CHARGER)) return 0;
        return state.is(Blocks.POWERED_RAIL) ? state.getValue(PoweredRailBlock.SHAPE).ordinal() + 1 : -1;
    }

    public static void changed(LevelChunk chunk, BlockPos pos, BlockState old, BlockState state) {
        if (old == null || !(chunk.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || PhantomTerrainSampler.isIsolated(level)) return;
        int before = kind(old), after = kind(state);
        var known = LEVELS.get(level);
        if (known != null) known.observeEdit(pos);
        if (before < 0 && after < 0) {
            // Only six indexed positions per charger, never a scan around ordinary edits.
            if (known != null && known.bridgeCandidates.containsKey(pos.asLong())) known.bridge(pos.asLong(), chunk.getBlockState(pos));
            return;
        }
        // onPlace can recursively reshape this very rail before the outer
        // setBlockState returns. The requested state is then stale.
        var current = chunk.getBlockState(pos);
        after = kind(current);
        if (before == after) {
            // Same-shape replacement by an energorail, or a command forcing its
            // powered bit off, needs a cheap state correction, not a graph walk.
            if (current.is(Blocks.POWERED_RAIL) && !current.getValue(PoweredRailBlock.POWERED)
                    && charged(level, pos)) network(level).refresh.add(pos.asLong());
            return;
        }
        network(level).put(pos.asLong(), after);
    }

    /** Called by vanilla rail power evaluation; constant time, including unloaded chargers. */
    public static boolean charged(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server)) return false;
        var network = LEVELS.get(server);
        // Native neighbor updates can precede CHUNK_LOAD during startup.
        if (network == null && server.getServer().isSameThread() && !PhantomTerrainSampler.isIsolated(server))
            network = network(server);
        if (network == null) return false;
        var entry = network.data.nodes.get(pos.asLong());
        return entry != null && entry.kind > 0 && entry.kind < 11 && entry.charged;
    }

    private static final class Network {
        final ServerLevel level;
        final Data data;
        final Long2ObjectOpenHashMap<LongOpenHashSet> byChunk = new Long2ObjectOpenHashMap<>();
        final LongLinkedOpenHashSet dirty = new LongLinkedOpenHashSet(), chunks = new LongLinkedOpenHashSet();
        final LongLinkedOpenHashSet knownChunks = new LongLinkedOpenHashSet();
        final LongOpenHashSet requestedChunks = new LongOpenHashSet();
        final LongOpenHashSet reconciledWhileReading = new LongOpenHashSet();
        final LongLinkedOpenHashSet discoverChunks = new LongLinkedOpenHashSet();
        final Long2ByteOpenHashMap discoveryAttempts = new Long2ByteOpenHashMap();
        final Long2LongOpenHashMap retryAt = new Long2LongOpenHashMap();
        final Long2IntOpenHashMap snapshotRevision = new Long2IntOpenHashMap();
        final ArrayDeque<ChunkIndex> discovered = new ArrayDeque<>();
        final LongLinkedOpenHashSet refresh = new LongLinkedOpenHashSet();
        final Long2IntOpenHashMap bridgeCandidates = new Long2IntOpenHashMap();
        final LongLinkedOpenHashSet bridges = new LongLinkedOpenHashSet();
        Job job;
        int indexCursor;
        Network(ServerLevel level) {
            this.level = level;
            data = level.getDataStorage().computeIfAbsent(Data.TYPE);
            var legacyChunks = data.migratePoweredRails();
            for (var entry : data.nodes.values()) {
                byChunk.computeIfAbsent(chunk(entry.pos), key -> new LongOpenHashSet()).add(entry.pos);
                dirty.add(entry.pos); // Recover an interrupted edit once after a restart.
                if (entry.kind == 0) candidates(entry.pos, 1);
            }
            // Read only previously indexed chunks. Palette decoding stays on the
            // bounded disk worker; no chunks are generated or loaded into the world.
            for (long key : legacyChunks) requestChunk(key);
        }
        void queueLoadedChunk(long key) {
            // A live chunk palette supersedes any earlier disk snapshot, including
            // a known-empty or bounded-failure result.
            if (requestedChunks.contains(key) || diskBusy && activeDiskKey == key) snapshotRevision.addTo(key, 1);
            knownChunks.remove(key);
            requestedChunks.add(key);
            discoverChunks.remove(key);
            chunks.add(key);
        }
        void chunkUnloaded(long key) {
            if (requestedChunks.contains(key) || diskBusy && activeDiskKey == key) snapshotRevision.addTo(key, 1);
            chunks.remove(key);
            if (requestedChunks.contains(key) && !knownChunks.contains(key)) discoverChunks.add(key);
        }
        void observeEdit(BlockPos pos) {
            long key = chunk(pos.asLong());
            if (requestedChunks.contains(key) || diskBusy && activeDiskKey == key) snapshotRevision.addTo(key, 1);
        }
        void put(long pos, int kind) {
            var old = data.nodes.get(pos);
            if (old != null && old.kind == kind || old == null && kind < 0) return;
            neighbors(pos, neighbor -> dirty.add(neighbor));
            if (old != null && old.kind == 0 && kind != 0) candidates(pos, -1);
            if (kind < 0) {
                data.nodes.remove(pos);
                var positions = byChunk.get(chunk(pos));
                if (positions != null && positions.remove(pos) && positions.isEmpty()) byChunk.remove(chunk(pos));
            } else {
                data.nodes.put(pos, new Entry(pos, kind, old != null && old.charged));
                byChunk.computeIfAbsent(chunk(pos), key -> new LongOpenHashSet()).add(pos);
                dirty.add(pos);
            }
            if (kind == 0 && (old == null || old.kind != 0)) candidates(pos, 1);
            // Seed after the edit too, including a newly connected slope or charger.
            neighbors(pos, neighbor -> dirty.add(neighbor));
            if (job != null) job.invalidated = true;
            data.setDirty();
        }
        void candidates(long packed, int change) {
            var pos = BlockPos.of(packed);
            for (var direction : Direction.values()) {
                long neighbor = pos.relative(direction).asLong();
                int count = bridgeCandidates.get(neighbor) + change;
                if (count <= 0) bridgeCandidates.remove(neighbor); else bridgeCandidates.put(neighbor, count);
                bridges.add(neighbor);
            }
        }
        void bridge(long packed, BlockState state) {
            // Rails and chargers retain their own node type. Vanilla transfers a
            // charger's strong signal through one solid neighbor to adjacent rails.
            if (kind(state) >= 0) return;
            var pos = BlockPos.of(packed);
            boolean relay = bridgeCandidates.containsKey(packed) && state.isRedstoneConductor(level, pos);
            put(packed, relay ? 11 : -1);
        }
        void tick() {
            int scans = 2;
            while (scans-- > 0 && !chunks.isEmpty()) {
                long key = chunks.removeFirstLong();
                var chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
                if (chunk != null) reconcile(chunk);
                else chunks.add(key);
            }
            applyDiscovered();
            scheduleDiscovery();
            int relayBudget = 128;
            while (relayBudget-- > 0 && !bridges.isEmpty()) {
                long key = bridges.removeFirstLong();
                var existing = data.nodes.get(key);
                if (!bridgeCandidates.containsKey(key)) {
                    if (existing != null && existing.kind == 11) put(key, -1);
                    continue;
                }
                var pos = BlockPos.of(key);
                var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk != null) bridge(key, chunk.getBlockState(pos));
            }
            int budget = GRAPH_BUDGET;
            while (budget-- > 0) {
                if (job == null) {
                    if (dirty.isEmpty()) break;
                    long seed = dirty.removeFirstLong();
                    if (!data.nodes.containsKey(seed)) continue;
                    job = new Job(seed);
                }
                if (job.invalidated) {
                    dirty.addAll(job.visited);
                    job = null;
                    continue;
                }
                if (!job.frontier.isEmpty()) {
                    long pos = job.frontier.dequeueLong();
                    var entry = data.nodes.get(pos);
                    if (entry == null) continue;
                    dirty.remove(pos);
                    job.powered |= entry.kind == 0;
                    neighbors(pos, job::visit);
                } else if (job.cursor < job.visited.size()) {
                    long pos = job.order.getLong(job.cursor++);
                    var entry = data.nodes.get(pos);
                    if (entry != null && entry.charged != job.powered) {
                        data.nodes.put(pos, new Entry(pos, entry.kind, job.powered));
                        data.setDirty();
                        refresh.add(pos);
                    }
                } else job = null;
            }
            // All graph flags settle before publishing power changes to loaded blocks.
            if (job != null || !dirty.isEmpty()) return;
            int writes = WORLD_BUDGET, visits = GRAPH_BUDGET;
            // Unloaded metadata must not consume the expensive block-write budget.
            while (visits-- > 0 && writes > 0 && !refresh.isEmpty()) {
                var pos = BlockPos.of(refresh.removeFirstLong());
                var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk == null) continue;
                var state = chunk.getBlockState(pos);
                if (!state.is(Blocks.POWERED_RAIL)) continue;
                writes--;
                boolean forced = charged(level, pos);
                if (state.getValue(PoweredRailBlock.POWERED) != forced)
                    level.setBlock(pos, state.setValue(PoweredRailBlock.POWERED, forced), Block.UPDATE_CLIENTS);
                if (!forced) level.neighborChanged(pos, Content.RAILWAY_CHARGER, null);
            }
        }
        void requestChunk(long key) {
            if (knownChunks.contains(key) || requestedChunks.contains(key)) return;
            requestedChunks.add(key);
            if (level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) != null)
                chunks.add(key);
            else discoverChunks.add(key);
        }
        void rememberEmptyChunk(long key) {
            if (byChunk.containsKey(key)) { knownChunks.remove(key); return; }
            knownChunks.add(key);
            while (knownChunks.size() > MAX_KNOWN_EMPTY_CHUNKS) knownChunks.removeFirstLong();
        }
        void scheduleDiscovery() {
            if (diskBusy || discoverChunks.isEmpty() || diskWorker == null || diskWorker.isShutdown()) return;
            long key = discoverChunks.removeFirstLong();
            long retryTick = retryAt.get(key);
            if (retryTick > level.getGameTime()) {
                discoverChunks.add(key);
                return;
            }
            int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
            if (level.getChunkSource().getChunkNow(x, z) != null) {
                chunks.add(key);
                return;
            }
            diskBusy = true;
            activeDiskKey = key;
            reconciledWhileReading.remove(key);
            var pos = new ChunkPos(x, z);
            var registries = level.registryAccess();
            int revision = snapshotRevision.get(key);
            try {
                CompletableFuture<ChunkIndex> read = level.getChunkSource().chunkMap.read(pos)
                        .thenApplyAsync(optional -> {
                            if (optional == null || optional.isEmpty()) return new ChunkIndex(key, revision, List.of());
                            var root = optional.get();
                            if (!"minecraft:full".equals(root.getStringOr("Status", "")))
                                return new ChunkIndex(key, revision, List.of());
                            var sections = ChunkBlockSnapshots.decode(root, registries);
                            if (sections == null) throw new IllegalArgumentException("Invalid block palette in " + pos);
                            var entries = new ArrayList<Entry>();
                            for (var section : sections.entrySet()) {
                                var blocks = section.getValue();
                                if (!blocks.maybeHas(state -> kind(state) >= 0)) continue;
                                int sectionY = section.getKey();
                                for (int y = 0; y < 16; y++) for (int blockZ = 0; blockZ < 16; blockZ++)
                                    for (int blockX = 0; blockX < 16; blockX++) {
                                        var state = blocks.get(blockX, y, blockZ);
                                        int type = kind(state);
                                        if (type < 0) continue;
                                        long packed = BlockPos.asLong(x * 16 + blockX, sectionY * 16 + y,
                                                z * 16 + blockZ);
                                        entries.add(new Entry(packed, type, false));
                                    }
                            }
                            return new ChunkIndex(key, revision, List.copyOf(entries));
                        }, diskWorker);
                diskFuture = read;
                read.whenCompleteAsync((index, failure) -> {
                            if (closing || LEVELS.get(level) != this) { releaseDiskRead(key); return; }
                            diskFuture = null;
                            if (failure != null) {
                                int attempts = discoveryAttempts.get(key) + 1;
                                discoveryAttempts.put(key, (byte)attempts);
                                if (attempts < 3) {
                                    retryAt.put(key, level.getGameTime() + 20L * attempts);
                                    discoverChunks.add(key);
                                } else {
                                    requestedChunks.remove(key);
                                    rememberEmptyChunk(key);
                                    System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.WARNING,
                                            "Railway chunk index read abandoned after bounded retries at " + pos + ": " + failure);
                                }
                                releaseDiskRead(key);
                                return;
                            }
                            if (revision != snapshotRevision.get(key)
                                    || level.getChunkSource().getChunkNow(x, z) != null) {
                                if (level.getChunkSource().getChunkNow(x, z) == null) {
                                    if (!knownChunks.contains(key) && !reconciledWhileReading.contains(key)) discoverChunks.add(key);
                                    else requestedChunks.remove(key);
                                } else chunks.add(key);
                                releaseDiskRead(key);
                                return;
                            }
                            discovered.addLast(index);
                        }, level.getServer());
            } catch (Throwable failure) {
                diskFuture = null;
                int attempts = discoveryAttempts.get(key) + 1;
                discoveryAttempts.put(key, (byte)attempts);
                if (attempts < 3) {
                    retryAt.put(key, level.getGameTime() + 20L * attempts);
                    discoverChunks.add(key);
                } else {
                    requestedChunks.remove(key);
                    rememberEmptyChunk(key);
                }
                releaseDiskRead(key);
            }
        }
        void releaseDiskRead(long key) {
            diskBusy = false;
            if (activeDiskKey == key) activeDiskKey = Long.MIN_VALUE;
            reconciledWhileReading.remove(key);
            if (!requestedChunks.contains(key)) snapshotRevision.remove(key);
            diskFuture = null;
        }
        void applyDiscovered() {
            var index = discovered.peekFirst();
            if (index == null) return;
            int currentRevision = snapshotRevision.get(index.key);
            var live = level.getChunkSource().getChunkNow(ChunkPos.getX(index.key), ChunkPos.getZ(index.key));
            if (index.revision != currentRevision || live != null) {
                discovered.removeFirst();
                indexCursor = 0;
                if (live != null) chunks.add(index.key);
                else if (!knownChunks.contains(index.key) && !reconciledWhileReading.contains(index.key)) discoverChunks.add(index.key);
                else requestedChunks.remove(index.key);
                releaseDiskRead(index.key);
                return;
            }
            int budget = DISCOVERED_NODES_PER_TICK;
            while (budget-- > 0 && indexCursor < index.entries.size()) {
                var entry = index.entries.get(indexCursor++);
                put(entry.pos, entry.kind);
            }
            if (indexCursor >= index.entries.size()) {
                discovered.removeFirst();
                rememberEmptyChunk(index.key);
                requestedChunks.remove(index.key);
                discoveryAttempts.remove(index.key);
                retryAt.remove(index.key);
                if (data.pendingReindexChunks.remove(index.key)) data.setDirty();
                indexCursor = 0;
                releaseDiskRead(index.key);
            }
        }
        void reconcile(LevelChunk chunk) {
            long key = chunk.getPos().pack();
            if (diskBusy && activeDiskKey == key) reconciledWhileReading.add(key);
            requestedChunks.remove(key);
            if (!(diskBusy && activeDiskKey == key)) snapshotRevision.remove(key);
            discoverChunks.remove(key);
            var previous = byChunk.get(key);
            var stale = previous == null ? new LongOpenHashSet() : new LongOpenHashSet(previous);
            var sections = chunk.getSections();
            for (int section = 0; section < sections.length; section++) {
                var blocks = sections[section];
                if (blocks == null || !blocks.maybeHas(state -> kind(state) >= 0)) continue;
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    int kind = kind(blocks.getBlockState(x, y, z));
                    if (kind < 0) continue;
                    long pos = BlockPos.asLong(chunk.getPos().getMinBlockX() + x, chunk.getMinY() + section * 16 + y,
                            chunk.getPos().getMinBlockZ() + z);
                    stale.remove(pos);
                    put(pos, kind);
                    if (kind == 0) for (var direction : Direction.values()) bridges.add(BlockPos.of(pos).relative(direction).asLong());
                    refresh.add(pos);
                }
            }
            for (long pos : stale) {
                var old = data.nodes.get(pos);
                if (old != null && old.kind == 11) bridge(pos, chunk.getBlockState(BlockPos.of(pos)));
                else put(pos, -1);
            }
            if (data.pendingReindexChunks.remove(key)) data.setDirty();
            rememberEmptyChunk(key);
        }
        void neighbors(long packed, LongConsumer accept) {
            var entry = data.nodes.get(packed);
            if (entry == null) return;
            var pos = BlockPos.of(packed);
            if (entry.kind == 0 || entry.kind == 11) {
                for (var direction : Direction.values()) {
                    long candidate = pos.relative(direction).asLong();
                    var other = data.nodes.get(candidate);
                    if (other != null && (entry.kind == 0 || other.kind != 11)) accept.accept(candidate);
                    else requestUnknownNeighbor(packed, candidate);
                }
                return;
            }
            for (var direction : Direction.values()) {
                long candidate = pos.relative(direction).asLong();
                var other = data.nodes.get(candidate);
                if (other != null && (other.kind == 0 || other.kind == 11)) accept.accept(candidate);
                // Missing track is discovered only along rail endpoints below.
                // Side-adjacent empty chunks cannot extend this rail path.
            }
            for (var direction : HORIZONTAL) {
                int height = endpoint(entry.kind, direction);
                if (height < 0) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    long candidate = pos.relative(direction).offset(0, dy, 0).asLong();
                    var other = data.nodes.get(candidate);
                    if (other != null && other.kind > 0 && other.kind < 11 && endpoint(other.kind, direction.getOpposite()) >= 0
                            && height == dy + endpoint(other.kind, direction.getOpposite())) accept.accept(candidate);
                    else requestUnknownNeighbor(packed, candidate);
                }
            }
        }
        void requestUnknownNeighbor(long from, long candidate) {
            long targetChunk = chunk(candidate);
            if (targetChunk != chunk(from) && !byChunk.containsKey(targetChunk)) requestChunk(targetChunk);
        }
    }
    private static final class Job {
        final LongOpenHashSet visited = new LongOpenHashSet();
        final LongArrayList order = new LongArrayList();
        final LongArrayFIFOQueue frontier = new LongArrayFIFOQueue();
        int cursor;
        boolean powered, invalidated;
        Job(long seed) { visit(seed); }
        void visit(long pos) { if (visited.add(pos)) { order.add(pos); frontier.enqueue(pos); } }
    }
    private static long chunk(long pos) { return ChunkPos.pack(BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4); }
    private static int endpoint(int kind, Direction direction) {
        var shape = SHAPES[kind - 1];
        return switch (shape) {
            case NORTH_SOUTH -> direction.getAxis() == Direction.Axis.Z ? 0 : -1;
            case EAST_WEST -> direction.getAxis() == Direction.Axis.X ? 0 : -1;
            case ASCENDING_EAST -> direction == Direction.EAST ? 1 : direction == Direction.WEST ? 0 : -1;
            case ASCENDING_WEST -> direction == Direction.WEST ? 1 : direction == Direction.EAST ? 0 : -1;
            case ASCENDING_NORTH -> direction == Direction.NORTH ? 1 : direction == Direction.SOUTH ? 0 : -1;
            case ASCENDING_SOUTH -> direction == Direction.SOUTH ? 1 : direction == Direction.NORTH ? 0 : -1;
            case SOUTH_EAST -> direction == Direction.SOUTH || direction == Direction.EAST ? 0 : -1;
            case SOUTH_WEST -> direction == Direction.SOUTH || direction == Direction.WEST ? 0 : -1;
            case NORTH_WEST -> direction == Direction.NORTH || direction == Direction.WEST ? 0 : -1;
            case NORTH_EAST -> direction == Direction.NORTH || direction == Direction.EAST ? 0 : -1;
            default -> -1;
        };
    }
}
