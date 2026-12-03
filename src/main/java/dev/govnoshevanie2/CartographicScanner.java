package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;

/** A copper consumer, with saved map progress and a bounded asynchronous chunk-request pipeline. */
public final class CartographicScanner {
    static final int PIXELS_PER_TICK = 20;
    private static final int PREFETCH_CHUNKS = 4;
    private static final TicketType TICKET = Registry.register(BuiltInRegistries.TICKET_TYPE,
            Govnoshevanie2.id("cartographic_scanner"), new TicketType(200L, TicketType.FLAG_LOADING));
    private static final IdentityHashMap<ServerLevel, Pool> POOLS = new IdentityHashMap<>();
    private CartographicScanner() {}

    static final class State {
        static final Codec<State> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.optionalFieldOf("map", -1).forGetter(s -> s.mapId),
                Codec.intRange(0, 16384).optionalFieldOf("cursor", 0).forGetter(s -> s.cursor),
                Codec.LONG.optionalFieldOf("last_work", -1L).forGetter(s -> s.lastWork),
                Codec.intRange(-1, 16383).optionalFieldOf("origin", -1).forGetter(s -> s.origin),
                Codec.intRange(0, MapScanOrder.LENGTH).optionalFieldOf("radial_cursor", 0).forGetter(s -> s.radialCursor)
        ).apply(i, State::new));
        int mapId, cursor, origin, radialCursor;
        long lastWork;
        transient ItemFrame frame;
        transient long nextFrameSearch;
        final transient Long2ObjectOpenHashMap<Job> held = new Long2ObjectOpenHashMap<>();
        final transient MapRaster.Sample current = new MapRaster.Sample(), north = new MapRaster.Sample();
        State() { this(-1, 0, -1); }
        State(int mapId, int cursor, long lastWork) { this(mapId, cursor, lastWork, -1, 0); }
        State(int mapId, int cursor, long lastWork, int origin, int radialCursor) {
            this.mapId = mapId; this.cursor = cursor; this.lastWork = lastWork;
            this.origin = origin; this.radialCursor = radialCursor;
        }
        void close(ServerLevel level) {
            releaseJobs(level); frame = null;
        }
        void releaseJobs(ServerLevel level) {
            if (held.isEmpty()) return;
            var pool = POOLS.get(level);
            if (pool != null) held.values().forEach(pool::release);
            held.clear();
        }
        void releaseReadyJobs(ServerLevel level) {
            var pool = POOLS.get(level);
            var iterator = held.values().iterator();
            while (iterator.hasNext()) {
                var job = iterator.next();
                if (!job.expired && MapRaster.sampleCached(level, job.position.getMinBlockX(),
                        job.position.getMinBlockZ(), 16, current) != MapRaster.CacheResult.READY) continue;
                iterator.remove();
                if (pool != null) pool.release(job);
            }
        }
    }

    /** Shared traversal for copies of one map whose scanners start in the same map pixel. */
    private static final class Frontier {
        int cursor, radialCursor;
        long lastTouch;
        Frontier(State state) { cursor = state.cursor; radialCursor = state.radialCursor; }
        void save(State state, long now) {
            cursor = state.cursor; radialCursor = state.radialCursor; lastTouch = now;
        }
    }

    public static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            var pool = POOLS.get(level);
            if (pool != null) pool.tick();
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            var pool = POOLS.remove(level);
            if (pool != null) pool.close();
        });
    }

    static boolean accepts(ServerLevel level, BlockPos scanner, MapItemSavedData map) {
        if (map == null || map.locked || !map.dimension.equals(level.dimension())) return false;
        int scale = 1 << map.scale;
        int minX = map.centerX - 64 * scale, minZ = map.centerZ - 64 * scale;
        int chunkX = scanner.getX() & ~15, chunkZ = scanner.getZ() & ~15;
        return chunkX < minX + 128 * scale && chunkZ < minZ + 128 * scale
                && chunkX + 16 > minX && chunkZ + 16 > minZ;
    }

    private static MapItemSavedData frameMap(ServerLevel level, BlockPos scanner, ItemFrame frame) {
        if (frame == null || frame.isRemoved() || frame.level() != level
                || !frame.blockPosition().relative(frame.getDirection().getOpposite()).equals(scanner)) return null;
        var map = MapItem.getSavedData(frame.getItem(), level);
        return accepts(level, scanner, map) ? map : null;
    }

    /** A scanner's native item frame is an input, not a victim of its conductor's contact damage. */
    static boolean protectsFrame(ItemFrame frame) {
        var support = frame.blockPosition().relative(frame.getDirection().getOpposite());
        var level = (ServerLevel) frame.level();
        var chunk = level.getChunkSource().getChunkNow(support.getX() >> 4, support.getZ() >> 4);
        return chunk != null && chunk.getBlockState(support).is(Content.CARTOGRAPHIC_SCANNER);
    }

    /** Returns true only for a paid work tick that actually samples at least one map pixel. */
    static boolean work(ServerLevel level, BlockPos scanner, State state) {
        long now = level.getGameTime();
        if (state.lastWork == now) return false;
        state.lastWork = now;
        var map = frameMap(level, scanner, state.frame);
        if (map == null && now >= state.nextFrameSearch) {
            state.nextFrameSearch = now + 10;
            for (var candidate : level.getEntitiesOfClass(ItemFrame.class, new AABB(scanner).inflate(1))) {
                map = frameMap(level, scanner, candidate);
                if (map != null) { state.frame = candidate; break; }
            }
        }
        if (map == null) { state.close(level); return false; }
        int mapId = state.frame.getItem().get(DataComponents.MAP_ID).id();
        int scale = 1 << map.scale;
        int origin = MapScanOrder.origin(scanner.getX(), map.centerX, scale)
                | MapScanOrder.origin(scanner.getZ(), map.centerZ, scale) << 7;
        if (mapId != state.mapId || origin != state.origin) {
            var frame = state.frame;
            state.close(level); state.frame = frame; state.mapId = mapId; state.cursor = 0;
            state.origin = origin; state.radialCursor = 0;
        }
        if (state.cursor == MapScanOrder.PIXELS) return false;
        var pool = POOLS.computeIfAbsent(level, Pool::new);
        long frontierKey = (long) mapId << 14 | origin;
        var frontier = pool.frontiers.get(frontierKey);
        if (frontier == null) {
            frontier = new Frontier(state); pool.frontiers.put(frontierKey, frontier);
        } else if (frontier.radialCursor > state.radialCursor) {
            state.releaseJobs(level);
            state.cursor = frontier.cursor; state.radialCursor = frontier.radialCursor;
        }
        frontier.lastTouch = now;
        if (state.cursor == MapScanOrder.PIXELS) return false;
        MapSurfaceCache.prefetch(level, map, origin, state.radialCursor);
        state.releaseReadyJobs(level);
        prefetchTerrain(level, map, state, pool);
        pool.lastWork = now;
        for (var job : state.held.values()) job.lastTouch = now;
        int written = 0, checked = 0;
        boolean mapChanged = false;
        int end = Math.min(MapScanOrder.LENGTH, state.radialCursor + MapScanOrder.SCAN_LIMIT);
        for (int scanCursor = state.radialCursor; scanCursor < end && state.cursor < MapScanOrder.PIXELS
                && written < PIXELS_PER_TICK && checked++ < MapScanOrder.SCAN_LIMIT; scanCursor++) {
            int pixel = MapScanOrder.pixel(scanCursor, origin);
            if (pixel < 0) {
                state.radialCursor++;
                continue;
            }
            int px = pixel & 127, pz = pixel >> 7;
            if ((map.colors[pixel] & 255) / 4 != 0) {
                state.cursor++; state.radialCursor++;
                continue;
            }
            int x = map.centerX + (px - 64) * scale, z = map.centerZ + (pz - 64) * scale;
            if (!level.getWorldBorder().isWithinBounds(new BlockPos(x, scanner.getY(), z))) {
                state.cursor++; state.radialCursor++;
                continue;
            }
            int northZ = pz == 0 ? z : z - scale;
            var cachedCurrent = MapRaster.sampleCached(level, x, z, scale, state.current);
            var cachedNorth = MapRaster.sampleCached(level, x, northZ, scale, state.north);
            if (cachedCurrent == MapRaster.CacheResult.READY && cachedNorth == MapRaster.CacheResult.READY) {
                mapChanged |= map.updateColor(px, pz, MapRaster.packed(map, px, pz, state.current, state.north));
                written++;
                state.cursor++; state.radialCursor++;
                continue;
            }
            if (cachedCurrent == MapRaster.CacheResult.PENDING || cachedNorth == MapRaster.CacheResult.PENDING) {
                break;
            }
            var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            var northChunk = level.getChunkSource().getChunkNow(x >> 4, northZ >> 4);
            if (chunk == null || northChunk == null) {
                pool.hold(state, x >> 4, z >> 4, chunk != null);
                pool.hold(state, x >> 4, northZ >> 4, northChunk != null);
                break;
            }
            MapRaster.sample(level, chunk, x, z, scale, state.current);
            MapRaster.sample(level, northChunk, x, northZ, scale, state.north);
            pool.used(x >> 4, z >> 4);
            pool.used(x >> 4, northZ >> 4);
            mapChanged |= map.updateColor(px, pz, MapRaster.packed(map, px, pz, state.current, state.north));
            state.cursor++; state.radialCursor++; written++;
        }
        state.releaseReadyJobs(level);
        frontier.save(state, now);
        if (mapChanged) {
            ItemFrame frame = state.frame;
            var stack = frame.getItem();
            var id = stack.get(DataComponents.MAP_ID);
            if (id != null) MapSurfaceCache.queueFrameMapUpdate(level, id, frame, map);
        }
        if (state.cursor < MapScanOrder.PIXELS && (written != 0 || !state.held.isEmpty()))
            WorkSoundLoop.touch(level, scanner, Content.CARTOGRAPHER_LOOP, 202, .65F);
        if (state.cursor == MapScanOrder.PIXELS) {
            state.releaseJobs(level);
        }
        return written != 0;
    }

    /** Prepare a small terrain window without drawing past the first unfinished pixel. */
    private static void prefetchTerrain(ServerLevel level, MapItemSavedData map, State state, Pool pool) {
        int scale = 1 << map.scale;
        int end = Math.min(MapScanOrder.LENGTH, state.radialCursor + MapScanOrder.SCAN_LIMIT);
        int candidates = 0;
        for (int cursor = state.radialCursor; cursor < end && state.held.size() < PREFETCH_CHUNKS
                && candidates < MapScanOrder.LOOKAHEAD_PIXELS; cursor++) {
            int pixel = MapScanOrder.pixel(cursor, state.origin);
            if (pixel < 0 || (map.colors[pixel] & 255) / 4 != 0) continue;
            int px = pixel & 127, pz = pixel >> 7;
            int x = map.centerX + (px - 64) * scale, z = map.centerZ + (pz - 64) * scale;
            if (!level.getWorldBorder().isWithinBounds(new BlockPos(x, level.getMinY(), z))) continue;
            candidates++;
            holdMissingTerrain(level, state, pool, x >> 4, z >> 4);
            if (state.held.size() < PREFETCH_CHUNKS)
                holdMissingTerrain(level, state, pool, x >> 4, (pz == 0 ? z : z - scale) >> 4);
        }
    }

    private static void holdMissingTerrain(ServerLevel level, State state, Pool pool, int x, int z) {
        long key = ChunkPos.pack(x, z);
        if (!state.held.containsKey(key) && MapSurfaceCache.needsTerrain(level, key))
            pool.hold(state, x, z, false);
    }

    private static final class Job {
        final ChunkPos position;
        long lastTouch, refreshed;
        boolean started, complete, expired;
        int holders;
        Job(int x, int z, long now) { position = new ChunkPos(x, z); lastTouch = refreshed = now; }
    }

    private static final class Pool implements AutoCloseable {
        final ServerLevel level;
        final Long2ObjectOpenHashMap<Job> jobs = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<Frontier> frontiers = new Long2ObjectOpenHashMap<>();
        final ArrayDeque<Job> queue = new ArrayDeque<>();
        int running;
        long lastWork;
        boolean closed;
        Pool(ServerLevel level) { this.level = level; }

        void hold(State state, int x, int z, boolean loaded) {
            long key = ChunkPos.pack(x, z);
            if (!state.held.containsKey(key) && state.held.size() >= PREFETCH_CHUNKS) return;
            var job = jobs.get(key);
            if (job == null) {
                if (!loaded && queue.size() >= 64) return;
                job = new Job(x, z, level.getGameTime()); jobs.put(key, job);
                if (loaded) {
                    job.started = job.complete = true;
                    level.getChunkSource().addTicketWithRadius(TICKET, job.position, 0);
                } else queue.addLast(job);
            }
            job.lastTouch = level.getGameTime();
            var previous = state.held.put(key, job);
            if (previous != job) {
                if (previous != null) release(previous);
                job.holders++;
            }
        }

        void tick() {
            long now = level.getGameTime();
            if (now % 100 == 0) frontiers.values().removeIf(frontier -> now - frontier.lastTouch > 200);
            if (now - lastWork > 1) {
                for (var job : jobs.values().toArray(Job[]::new)) discard(job);
                queue.clear();
                return;
            }
            for (var job : jobs.values().toArray(Job[]::new)) {
                if (job.lastTouch < now - (job.holders == 0 ? 100 : 1)) discard(job);
                else if (job.started && now - job.refreshed >= 40) {
                    level.getChunkSource().addTicketWithRadius(TICKET, job.position, 0);
                    job.refreshed = now;
                }
            }
            int cached = 0;
            for (var job : jobs.values()) if (job.holders == 0) cached++;
            while (cached > 64) {
                Job oldest = null;
                for (var job : jobs.values()) if (job.holders == 0 && (oldest == null || job.lastTouch < oldest.lastTouch)) oldest = job;
                if (oldest == null) break;
                discard(oldest); cached--;
            }
            while (running < 2 && !queue.isEmpty()) {
                var job = queue.removeFirst();
                if (job.expired) continue;
                job.started = true; running++;
                level.getChunkSource().addTicketAndLoadWithRadius(TICKET, job.position, 0)
                        .whenCompleteAsync((result, failure) -> {
                            running--;
                            if (!closed && !job.expired) {
                                job.complete = failure == null;
                                if (failure != null) discard(job);
                            }
                        }, level.getServer());
            }
        }

        void release(Job job) {
            if (job.expired) return;
            if (--job.holders > 0) return;
            if (job.complete) job.lastTouch = level.getGameTime();
            else discard(job);
        }

        void used(int x, int z) {
            var job = jobs.get(ChunkPos.pack(x,z));
            if (job != null) job.lastTouch = level.getGameTime();
        }

        void discard(Job job) {
            if (job.expired) return;
            job.expired = true;
            jobs.remove(job.position.pack(), job);
            if (job.started) level.getChunkSource().removeTicketWithRadius(TICKET, job.position, 0);
        }

        @Override public void close() {
            closed = true;
            for (var job : jobs.values().toArray(Job[]::new)) discard(job);
            queue.clear();
            frontiers.clear();
        }
    }
}
