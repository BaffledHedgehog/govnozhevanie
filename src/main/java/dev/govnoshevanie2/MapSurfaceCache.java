package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/** Persistent, bounded snapshots of the 256 visible columns in a chunk. */
public final class MapSurfaceCache {
    static final int PENDING = -1, MISSING = -2;
    static final int VERSION = 1, COLUMNS = 256, LRU_LIMIT = 512;
    private static final int MIP_GROUPS = 341;
    private static final int[] MIP_OFFSETS = {0, 256, 320, 336, 340};
    private static final int COLUMN_BUDGET = 1024, MAX_READS = 64, MAX_QUEUED_READS = 256;
    private static final Codec<int[]> INT_ARRAY = Codec.INT_STREAM.xmap(IntStream::toArray, Arrays::stream);
    static final Codec<Persisted> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("version").forGetter(Persisted::version),
            Codec.BOOL.fieldOf("complete").forGetter(Persisted::complete),
            INT_ARRAY.fieldOf("columns").forGetter(Persisted::columns)
    ).apply(i, Persisted::new));
    private static final IdentityHashMap<ServerLevel, WorldCache> WORLDS = new IdentityHashMap<>();

    record Persisted(int version, boolean complete, int[] columns) {}
    private record ColumnRef(long chunkKey, int column) {}
    private record FrameMapUpdate(MapId id, ItemFrame frame, MapItemSavedData data) {}
    private record WarmJob(LevelChunk chunk, Snapshot snapshot, int next) {
        WarmJob advance() { return new WarmJob(chunk, snapshot, next + 1); }
    }

    /** Mutable arrays are runtime-only; published attachment snapshots always receive a copy. */
    private static final class Snapshot {
        final int[] columns = new int[COLUMNS];
        final BitSet ready = new BitSet(COLUMNS), dirty = new BitSet(COLUMNS), queued = new BitSet(COLUMNS);
        final int[] mipColors = new int[MIP_GROUPS], mipHeightSums = new int[MIP_GROUPS], mipWaterSums = new int[MIP_GROUPS];
        boolean invalidated, needsPersist = true, mipsValid, mipsQueued;
        Snapshot() {}
        Snapshot(Persisted persisted) {
            System.arraycopy(persisted.columns, 0, columns, 0, COLUMNS);
            ready.set(0, COLUMNS);
            needsPersist = false;
        }
        boolean complete() { return ready.nextClearBit(0) >= COLUMNS; }
    }

    private static final class WorldCache {
        final ServerLevel level;
        final LinkedHashMap<Long, Snapshot> snapshots = new LinkedHashMap<>(64, .75F, true);
        final LinkedHashMap<Long, Boolean> missing = new LinkedHashMap<>(64, .75F, true);
        final LinkedHashMap<Long, WarmJob> warming = new LinkedHashMap<>();
        final LinkedHashMap<Long, LevelChunk> warmQueue = new LinkedHashMap<>();
        final LinkedHashMap<Long, LevelChunk> loadQueue = new LinkedHashMap<>();
        final ArrayDeque<ColumnRef> dirtyColumns = new ArrayDeque<>();
        final ArrayDeque<Long> mipQueue = new ArrayDeque<>();
        final ArrayDeque<Long> readQueue = new ArrayDeque<>();
        final LongOpenHashSet queuedReads = new LongOpenHashSet(), inFlight = new LongOpenHashSet(), invalidatedReads = new LongOpenHashSet();
        final LinkedHashMap<Long, Persisted> writeQueue = new LinkedHashMap<>();
        final LinkedHashMap<Integer, FrameMapUpdate> frameMapUpdates = new LinkedHashMap<>();
        final Set<net.minecraft.server.level.ServerPlayer> frameViewers = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<CompletableFuture<Void>> pendingStorageWrites = ConcurrentHashMap.newKeySet();
        final SimpleRegionStorage storage;
        int writesInFlight;
        WorldCache(ServerLevel level) {
            this.level = level;
            var dimensionFolder = DimensionType.getStorageFolder(level.dimension(),
                    level.getServer().getWorldPath(LevelResource.ROOT));
            var path = dimensionFolder.resolve("govnoshevanie2").resolve("map_surface");
            var info = new RegionStorageInfo(level.getServer().getWorldData().getLevelName(), level.dimension(), "map_surface");
            storage = new SimpleRegionStorage(info, path, level.getServer().getFixerUpper(), false, DataFixTypes.LEVEL);
        }

        void tick() {
            int budget = COLUMN_BUDGET;
            while (budget > 0 && !dirtyColumns.isEmpty()) {
                ColumnRef ref = dirtyColumns.removeFirst();
                Snapshot snapshot = snapshots.get(ref.chunkKey);
                if (snapshot == null || !snapshot.dirty.get(ref.column)) continue;
                LevelChunk chunk = loaded(ref.chunkKey);
                if (chunk == null) continue;
                refresh(chunk, ref.chunkKey, ref.column, snapshot);
                budget--;
            }
            while (budget > 0 && !warming.isEmpty()) {
                Map.Entry<Long, WarmJob> first = warming.entrySet().iterator().next();
                long key = first.getKey(); WarmJob job = first.getValue();
                if (loaded(key) != job.chunk) { warming.remove(key); continue; }
                int column = job.next;
                if (!job.snapshot.ready.get(column)) {
                    job.snapshot.columns[column] = compute(job.chunk, column);
                    job.snapshot.ready.set(column);
                    budget--;
                }
                if (job.next + 1 >= COLUMNS) {
                    warming.remove(key);
                    publish(key, job.snapshot);
                    queueMips(key, job.snapshot);
                } else warming.put(key, job.advance());
            }
            while (warming.size() < 256 && !warmQueue.isEmpty()) {
                var next = warmQueue.entrySet().iterator().next();
                long key = next.getKey(); LevelChunk chunk = next.getValue();
                warmQueue.remove(key);
                if (loaded(key) == chunk) scheduleWarm(chunk, key);
            }
            if (!mipQueue.isEmpty()) {
                long key = mipQueue.removeFirst();
                Snapshot snapshot = snapshots.get(key);
                if (snapshot != null) {
                    snapshot.mipsQueued = false;
                    if (snapshot.complete() && snapshot.dirty.isEmpty()) {
                        if (!snapshot.mipsValid) buildMips(snapshot);
                    }
                }
            }
            while (readQueue.size() < MAX_QUEUED_READS && !loadQueue.isEmpty()) {
                var next = loadQueue.entrySet().iterator().next();
                long key = next.getKey(); LevelChunk chunk = next.getValue();
                loadQueue.remove(key);
                if (loaded(key) == chunk && !requestRead(key)) loadQueue.put(key, chunk);
            }
            while (inFlight.size() < MAX_READS && !readQueue.isEmpty()) {
                long key = readQueue.removeFirst();
                if (!queuedReads.remove(key)) continue;
                ChunkPos pos = ChunkPos.unpack(key);
                inFlight.add(key);
                CompletableFuture<java.util.Optional<CompoundTag>> read;
                try { read = storage.read(pos); }
                catch (RuntimeException failure) { inFlight.remove(key); missing.put(key, true); trim(); continue; }
                read.whenCompleteAsync((tag, failure) -> {
                    inFlight.remove(key);
                    if (WORLDS.get(level) != this) return;
                    if (invalidatedReads.remove(key)) {
                        LevelChunk loadedChunk = loaded(key);
                        if (loadedChunk != null) scheduleWarm(loadedChunk, key);
                        else {
                            missing.remove(key);
                            requestRead(key);
                        }
                        trim();
                        return;
                    }
                    // A concurrently loaded chunk is authoritative; never publish an older disk read.
                    LevelChunk current = loaded(key);
                    if (current != null) {
                        if (snapshots.containsKey(key)) { trim(); return; }
                        Persisted persisted = failure == null && tag != null && tag.isPresent()
                                ? readPersisted(tag.get()) : null;
                        if (persisted != null && persisted.version == VERSION && persisted.complete
                                && persisted.columns.length == COLUMNS) {
                            Snapshot loadedSnapshot = new Snapshot(persisted);
                            snapshots.put(key, loadedSnapshot); missing.remove(key); queueMips(key, loadedSnapshot);
                        }
                        else { missing.put(key, true); scheduleWarm(current, key); }
                        trim();
                        return;
                    }
                    Persisted persisted = failure == null && tag != null && tag.isPresent()
                            ? readPersisted(tag.get()) : null;
                    if (persisted != null && persisted.version == VERSION && persisted.complete
                            && persisted.columns.length == COLUMNS) {
                        Snapshot loadedSnapshot = new Snapshot(persisted);
                        snapshots.put(key, loadedSnapshot); queueMips(key, loadedSnapshot);
                        missing.remove(key);
                    } else missing.put(key, true);
                    trim();
                }, level.getServer());
            }
            int writes = 4;
            while (writes-- > 0 && !writeQueue.isEmpty()) {
                if (writesInFlight >= 16) break;
                var entry = writeQueue.entrySet().iterator().next();
                long key = entry.getKey(); Persisted value = entry.getValue();
                writeQueue.remove(key);
                writesInFlight++;
                write(ChunkPos.unpack(key), encodePersisted(value)).whenCompleteAsync((ignored, failure) -> {
                    writesInFlight--;
                    if (failure != null && WORLDS.get(level) == this)
                        System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.WARNING,
                                "Map surface profile write failed: " + failure.getClass().getSimpleName());
                }, level.getServer());
            }
            flushFrameMapUpdates();
            trim();
        }

        void queueFrameMapUpdate(MapId id, ItemFrame frame, MapItemSavedData data) {
            if (!frameMapUpdates.containsKey(id.id()))
                frameMapUpdates.put(id.id(), new FrameMapUpdate(id, frame, data));
        }

        private void flushFrameMapUpdates() {
            if (frameMapUpdates.isEmpty()) return;
            try {
                for (FrameMapUpdate update : frameMapUpdates.values()) {
                    frameViewers.clear();
                    sendFrameMapUpdate(update, update.frame());
                    // A viewer may be watching a copy far away from the scanner itself.
                    var frames = ((dev.govnoshevanie2.mixin.CartographerBagTrackingAccess) update.data()).gv2$mapFrames();
                    for (var marker : frames.values()) {
                        if (marker.entityId() == update.frame().getId()) continue;
                        var entity = level.getEntity(marker.entityId());
                        if (entity instanceof ItemFrame frame && frame.blockPosition().equals(marker.pos())
                                && update.id().equals(frame.getItem().get(net.minecraft.core.component.DataComponents.MAP_ID)))
                            sendFrameMapUpdate(update, frame);
                        else if (level.getChunkSource().getChunkNow(marker.pos().getX() >> 4, marker.pos().getZ() >> 4) != null) {
                            // Saved frame entity IDs change on reload; search only this loaded marker block.
                            for (var candidate : level.getEntitiesOfClass(ItemFrame.class, new net.minecraft.world.phys.AABB(marker.pos())))
                                if (candidate.blockPosition().equals(marker.pos())) sendFrameMapUpdate(update, candidate);
                        }
                    }
                }
            } finally {
                frameViewers.clear();
                frameMapUpdates.clear();
            }
        }

        private void sendFrameMapUpdate(FrameMapUpdate update, ItemFrame frame) {
            if (frame.isRemoved() || frame.level() != level
                    || !update.id().equals(frame.getItem().get(net.minecraft.core.component.DataComponents.MAP_ID))) return;
            for (var viewer : PlayerLookup.tracking(frame)) {
                if (viewer.isRemoved() || viewer.level() != level || !frameViewers.add(viewer)) continue;
                update.data().tickCarriedBy(viewer, frame.getItem(), frame);
                var packet = update.data().getUpdatePacket(update.id(), viewer);
                if (packet != null) viewer.connection.send(packet);
            }
        }

        int column(int blockX, int blockZ) {
            int cx = blockX >> 4, cz = blockZ >> 4, local = (blockZ & 15) * 16 + (blockX & 15);
            long key = ChunkPos.pack(cx, cz);
            Snapshot snapshot = snapshots.get(key);
            if (snapshot == null) {
                LevelChunk chunk = loaded(key);
                if (chunk != null) {
                    if (missing.containsKey(key)) { scheduleWarm(chunk, key); return PENDING; }
                    requestRead(key);
                    return PENDING;
                } else {
                    if (missing.containsKey(key)) return MISSING;
                    requestRead(key);
                    return PENDING;
                }
            }
            if (snapshot.dirty.get(local)) {
                LevelChunk chunk = loaded(key);
                if (chunk == null) { discardUnloadedSnapshot(key, snapshot); requestRead(key); return PENDING; }
                refresh(chunk, key, local, snapshot);
            }
            if (!snapshot.ready.get(local)) {
                if (loaded(key) == null) { discardUnloadedSnapshot(key, snapshot); requestRead(key); }
                return PENDING;
            }
            return snapshot.columns[local];
        }

        MapRaster.CacheResult sample(int x, int z, int scale, MapRaster.Sample out) {
            if (scale < 1 || scale > 16 || (scale & (scale - 1)) != 0) return MapRaster.CacheResult.MISSING;
            if ((x & (scale - 1)) != 0 || (z & (scale - 1)) != 0) return sampleUnaligned(x, z, scale, out);
            long key = ChunkPos.pack(x >> 4, z >> 4);
            Snapshot snapshot = snapshots.get(key);
            if (snapshot == null) {
                LevelChunk chunk = loaded(key);
                if (chunk != null) {
                    if (missing.containsKey(key)) { scheduleWarm(chunk, key); return MapRaster.CacheResult.PENDING; }
                    requestRead(key); return MapRaster.CacheResult.PENDING;
                }
                if (missing.containsKey(key)) return MapRaster.CacheResult.MISSING;
                requestRead(key); return MapRaster.CacheResult.PENDING;
            }
            if (!snapshot.dirty.isEmpty()) {
                LevelChunk chunk = loaded(key);
                if (chunk == null) {
                    discardUnloadedSnapshot(key, snapshot);
                    requestRead(key);
                    return MapRaster.CacheResult.PENDING;
                }
                int refreshed = 0;
                for (int dirty = snapshot.dirty.nextSetBit(0); dirty >= 0 && refreshed < 32;
                     dirty = snapshot.dirty.nextSetBit(dirty + 1)) {
                    refresh(chunk, key, dirty, snapshot); refreshed++;
                }
                if (!snapshot.dirty.isEmpty()) return MapRaster.CacheResult.PENDING;
            }
            if (!snapshot.complete()) {
                if (loaded(key) == null) {
                    discardUnloadedSnapshot(key, snapshot);
                    requestRead(key);
                }
                return MapRaster.CacheResult.PENDING;
            }
            if (!snapshot.mipsValid) buildMips(snapshot);
            int mip = Integer.numberOfTrailingZeros(scale);
            int side = 16 / scale;
            int index = MIP_OFFSETS[mip] + ((z & 15) / scale) * side + ((x & 15) / scale);
            int color = snapshot.mipColors[index];
            if (color < 0 || color >= out.counts.length) return MapRaster.CacheResult.MISSING;
            out.color = MapColor.byId(color);
            int area = scale * scale;
            out.height = (double) snapshot.mipHeightSums[index] / area;
            out.water = (double) snapshot.mipWaterSums[index] / area;
            return MapRaster.CacheResult.READY;
        }

        private MapRaster.CacheResult sampleUnaligned(int x, int z, int scale, MapRaster.Sample out) {
            Arrays.fill(out.counts, 0);
            long heights = 0, waters = 0;
            boolean missingSample = false, pendingSample = false;
            for (int dx = 0; dx < scale; dx++) for (int dz = 0; dz < scale; dz++) {
                int value = column(x + dx, z + dz);
                if (value == PENDING) { pendingSample = true; continue; }
                if (value == MISSING) { missingSample = true; continue; }
                out.counts[colorId(value)]++;
                heights += height(level, value); waters += waterDepth(value);
            }
            if (pendingSample) return MapRaster.CacheResult.PENDING;
            if (missingSample) return MapRaster.CacheResult.MISSING;
            int winner = 0;
            for (int i = 1; i < out.counts.length; i++) if (out.counts[i] > out.counts[winner]) winner = i;
            out.color = MapColor.byId(winner);
            out.height = (double) heights / (scale * scale);
            out.water = (double) waters / (scale * scale);
            return MapRaster.CacheResult.READY;
        }

        void warm(LevelChunk chunk, boolean generated) {
            long key = chunk.getPos().pack();
            if (generated) {
                if (inFlight.contains(key)) invalidatedReads.add(key);
                missing.remove(key); snapshots.remove(key); warming.remove(key); warmQueue.remove(key);
                putWrite(key, new Persisted(VERSION, false, new int[0]));
                scheduleWarm(chunk, key);
                Snapshot fresh = snapshots.get(key);
                if (fresh != null) fresh.invalidated = true;
                return;
            }
            if (!snapshots.containsKey(key)) {
                missing.remove(key);
                if (!requestRead(key) && loadQueue.size() < 4096) loadQueue.put(key, chunk);
            }
        }

        void changed(LevelChunk chunk, BlockPos pos) {
            long key = chunk.getPos().pack();
            int col = (pos.getZ() & 15) * 16 + (pos.getX() & 15);
            Snapshot snapshot = snapshots.get(key);
            if (inFlight.contains(key)) invalidatedReads.add(key);
            missing.remove(key);
            if (snapshot != null) {
                if (!snapshot.invalidated) putWrite(key, new Persisted(VERSION, false, new int[0]));
                snapshot.invalidated = true;
                snapshot.needsPersist = true;
                snapshot.mipsValid = false;
                snapshot.dirty.set(col);
                if (!snapshot.queued.get(col) && dirtyColumns.size() < 4096) {
                    snapshot.queued.set(col);
                    dirtyColumns.addLast(new ColumnRef(key, col));
                }
            } else {
                snapshots.remove(key);
                warming.remove(key);
                putWrite(key, new Persisted(VERSION, false, new int[0]));
                scheduleWarm(chunk, key);
                Snapshot warmingSnapshot = snapshots.get(key);
                if (warmingSnapshot != null) warmingSnapshot.invalidated = true;
            }
        }

        void unload(LevelChunk chunk) {
            long key = chunk.getPos().pack();
            Snapshot snapshot = snapshots.get(key);
            if (snapshot != null) {
                if (snapshot.complete() && snapshot.dirty.isEmpty()) publish(key, snapshot);
                else discardUnloadedSnapshot(key, snapshot);
            }
            if (inFlight.contains(key)) invalidatedReads.add(key);
            if (queuedReads.remove(key)) readQueue.remove(key);
            loadQueue.remove(key);
            warmQueue.remove(key);
        }

        private void discardUnloadedSnapshot(long key, Snapshot snapshot) {
            if (snapshots.get(key) != snapshot) return;
            if (inFlight.contains(key)) invalidatedReads.add(key);
            if (queuedReads.remove(key)) readQueue.remove(key);
            if (!snapshot.invalidated) putWrite(key, new Persisted(VERSION, false, new int[0]));
            snapshot.invalidated = true;
            snapshots.remove(key);
            warming.remove(key);
            warmQueue.remove(key);
            loadQueue.remove(key);
            mipQueue.remove(key);
            dirtyColumns.removeIf(ref -> ref.chunkKey == key);
        }

        void prefetch(long chunkKey) { requestRead(chunkKey); }

        private LevelChunk loaded(long key) {
            ChunkPos pos = ChunkPos.unpack(key);
            return level.getChunkSource().getChunkNow(pos.x(), pos.z());
        }

        private void scheduleWarm(LevelChunk chunk, long key) {
            if (warming.containsKey(key) || snapshots.containsKey(key) && snapshots.get(key).complete()) return;
            if (warming.size() >= 256) {
                if (warmQueue.size() < 4096) warmQueue.put(key, chunk);
                return;
            }
            Snapshot snapshot = new Snapshot();
            snapshots.put(key, snapshot);
            warming.put(key, new WarmJob(chunk, snapshot, 0));
            trim();
        }

        private void refresh(LevelChunk chunk, long key, int col, Snapshot snapshot) {
            snapshot.columns[col] = compute(chunk, col);
            snapshot.ready.set(col);
            snapshot.dirty.clear(col);
            snapshot.queued.clear(col);
            if (snapshot.dirty.isEmpty() && snapshot.complete()) {
                publish(key, snapshot);
                queueMips(key, snapshot);
            }
        }

        private void queueMips(long key, Snapshot snapshot) {
            if (snapshot.mipsValid || snapshot.mipsQueued || !snapshot.complete() || !snapshot.dirty.isEmpty()) return;
            if (mipQueue.size() >= LRU_LIMIT) return;
            snapshot.mipsQueued = true;
            mipQueue.addLast(key);
        }

        private void buildMips(Snapshot snapshot) {
            for (int column = 0; column < COLUMNS; column++) {
                int packed = snapshot.columns[column];
                snapshot.mipColors[column] = colorId(packed);
                snapshot.mipHeightSums[column] = height(level, packed);
                snapshot.mipWaterSums[column] = waterDepth(packed);
            }
            for (int mip = 1; mip < 5; mip++) {
                int scale = 1 << mip, side = 16 / scale, offset = MIP_OFFSETS[mip];
                int[] counts = new int[64];
                for (int tz = 0; tz < side; tz++) for (int tx = 0; tx < side; tx++) {
                    Arrays.fill(counts, 0);
                    int heightSum = 0, waterSum = 0;
                    for (int dz = 0; dz < scale; dz++) for (int dx = 0; dx < scale; dx++) {
                        int packed = snapshot.columns[(tz * scale + dz) * 16 + tx * scale + dx];
                        counts[colorId(packed)]++;
                        heightSum += height(level, packed);
                        waterSum += waterDepth(packed);
                    }
                    int winner = 0;
                    for (int color = 1; color < counts.length; color++)
                        if (counts[color] > counts[winner]) winner = color;
                    int index = offset + tz * side + tx;
                    snapshot.mipColors[index] = winner;
                    snapshot.mipHeightSums[index] = heightSum;
                    snapshot.mipWaterSums[index] = waterSum;
                }
            }
            snapshot.mipsValid = true;
        }

        private void publish(long key, Snapshot snapshot) {
            if (!snapshot.needsPersist || !snapshot.complete() || !snapshot.dirty.isEmpty()) return;
            int[] immutable = snapshot.columns.clone();
            putWrite(key, new Persisted(VERSION, true, immutable));
            snapshot.invalidated = false;
            snapshot.needsPersist = false;
        }

        private int compute(LevelChunk chunk, int column) {
            int lx = column & 15, lz = column >> 4;
            ServerLevel level = (ServerLevel) chunk.getLevel();
            int y = Math.max(level.getMinY(), chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, lx, lz));
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(chunk.getPos().getMinBlockX() + lx, y,
                    chunk.getPos().getMinBlockZ() + lz);
            var state = chunk.getBlockState(pos);
            while (y > level.getMinY() && state.getMapColor(level, pos) == MapColor.NONE) {
                pos.setY(--y); state = chunk.getBlockState(pos);
            }
            int depth = 0;
            if (!state.getFluidState().isEmpty()) {
                for (int below = y - 1; below >= level.getMinY()
                        && !chunk.getBlockState(pos.setY(below)).getFluidState().isEmpty(); below--) depth++;
                pos.setY(y);
                state = MapRaster.surfaceState(level, state, pos);
            }
            int color = state.getMapColor(level, pos).id & 63;
            int relativeHeight = Math.max(0, Math.min(4095, y - level.getMinY()));
            return color | (relativeHeight << 6) | (Math.min(depth, 4095) << 18);
        }

        private boolean requestRead(long key) {
            if (snapshots.containsKey(key) || missing.containsKey(key) || inFlight.contains(key)
                    || queuedReads.contains(key)) return true;
            if (readQueue.size() >= MAX_QUEUED_READS) return false;
            queuedReads.add(key); readQueue.addLast(key);
            return true;
        }

        private void putWrite(long key, Persisted value) {
            if (!value.complete) {
                // Invalidation is authoritative and native IOWorker coalesces by ChunkPos.
                writeQueue.remove(key);
                write(ChunkPos.unpack(key), encodePersisted(value));
                missing.remove(key);
                return;
            }
            if (writeQueue.size() >= 4096 && !writeQueue.containsKey(key)) {
                Long oldest = writeQueue.keySet().iterator().next();
                writeQueue.remove(oldest);
            }
            writeQueue.put(key, value);
            missing.remove(key);
        }

        void close() {
            try {
                for (var entry : writeQueue.entrySet())
                    write(ChunkPos.unpack(entry.getKey()), encodePersisted(entry.getValue()));
                writeQueue.clear();
                while (!pendingStorageWrites.isEmpty()) {
                    CompletableFuture.allOf(pendingStorageWrites.toArray(CompletableFuture[]::new)).join();
                }
            }
            catch (Exception failure) {
                System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.WARNING,
                        "Map surface cache storage close failed: " + failure.getClass().getSimpleName());
            }
            finally {
                try { storage.close(); }
                catch (Exception failure) {
                    System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.WARNING,
                            "Map surface cache storage close failed: " + failure.getClass().getSimpleName());
                }
            }
        }

        CompletableFuture<Void> write(ChunkPos pos, CompoundTag tag) {
            CompletableFuture<Void> future = storage.write(pos, tag);
            pendingStorageWrites.add(future);
            future.whenComplete((ignored, failure) -> pendingStorageWrites.remove(future));
            return future;
        }

        void storedWriteCompleted(long key) {
            missing.remove(key);
            if (inFlight.contains(key)) invalidatedReads.add(key);
        }

        private void trim() {
            while (snapshots.size() + missing.size() > LRU_LIMIT) {
                Long oldestSnapshot = snapshots.isEmpty() ? null : snapshots.keySet().iterator().next();
                Long oldestMissing = missing.isEmpty() ? null : missing.keySet().iterator().next();
                if (oldestSnapshot == null) missing.remove(oldestMissing);
                else if (!warming.containsKey(oldestSnapshot)) snapshots.remove(oldestSnapshot);
                else if (oldestMissing != null) missing.remove(oldestMissing);
                else {
                    Long evict = null;
                    for (long key : snapshots.keySet()) if (!warming.containsKey(key)) { evict = key; break; }
                    if (evict == null) break;
                    snapshots.remove(evict);
                }
            }
        }
    }

    private MapSurfaceCache() {}

    static void initialize() {
        // Keep attachment registration eager, including for worlds whose chunks were saved earlier.
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            if (!PhantomTerrainSampler.isIsolated(level)) cache(level).warm(chunk, generated);
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            WorldCache cache = WORLDS.get(level);
            if (cache != null) cache.unload(chunk);
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            WorldCache cache = WORLDS.get(level);
            if (cache != null) cache.tick();
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            WorldCache removed = WORLDS.remove(level);
            if (removed != null) removed.close();
        });
        MapSurfaceBackfill.initialize();
    }

    public static void changed(LevelChunk chunk, BlockPos pos) {
        if (!(chunk.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        MapSurfaceBackfill.changed(chunk);
        cache(level).changed(chunk, pos);
    }

    static int column(ServerLevel level, int x, int z) { return cache(level).column(x, z); }

    static MapRaster.CacheResult sample(ServerLevel level, int x, int z, int scale, MapRaster.Sample out) {
        return cache(level).sample(x, z, scale, out);
    }

    static int colorId(int packed) { return packed & 63; }
    static int height(ServerLevel level, int packed) { return level.getMinY() + ((packed >>> 6) & 4095); }
    static int waterDepth(int packed) { return (packed >>> 18) & 4095; }

    static void queueFrameMapUpdate(ServerLevel level, MapId id, ItemFrame frame, MapItemSavedData data) {
        cache(level).queueFrameMapUpdate(id, frame, data);
    }

    static void prefetch(ServerLevel level, MapItemSavedData map, int origin, int radialCursor) {
        WorldCache cache = cache(level);
        int scale = 1 << map.scale;
        int end = Math.min(MapScanOrder.LENGTH, radialCursor + MapScanOrder.SCAN_LIMIT);
        int candidates = 0;
        for (int cursor = radialCursor; cursor < end && candidates < MapScanOrder.LOOKAHEAD_PIXELS; cursor++) {
            int pixel = MapScanOrder.pixel(cursor, origin);
            if (pixel < 0) continue;
            int px = pixel & 127, pz = pixel >> 7;
            if ((map.colors[pixel] & 255) / 4 != 0) continue;
            int x = map.centerX + (px - 64) * scale, z = map.centerZ + (pz - 64) * scale;
            if (!level.getWorldBorder().isWithinBounds(new BlockPos(x, level.getMinY(), z))) continue;
            candidates++;
            cache.prefetch(ChunkPos.pack(x >> 4, z >> 4));
            int northZ = pz == 0 ? z : z - scale;
            cache.prefetch(ChunkPos.pack(x >> 4, northZ >> 4));
        }
    }

    static boolean needsTerrain(ServerLevel level, long chunkKey) {
        WorldCache world = cache(level);
        return !world.snapshots.containsKey(chunkKey) && world.missing.containsKey(chunkKey)
                && level.getChunkSource().getChunkNow(ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey)) == null;
    }

    private static WorldCache cache(ServerLevel level) {
        return WORLDS.computeIfAbsent(level, WorldCache::new);
    }

    static Persisted readPersisted(CompoundTag root) {
        return CODEC.parse(NbtOps.INSTANCE, root).result().orElse(null);
    }

    static CompoundTag encodePersisted(Persisted persisted) {
        return (CompoundTag) CODEC.encodeStart(NbtOps.INSTANCE, persisted).result().orElseThrow();
    }

    static CompletableFuture<java.util.Optional<Persisted>> readStored(ServerLevel level, ChunkPos pos) {
        return cache(level).storage.read(pos).thenApply(optional -> optional.map(MapSurfaceCache::readPersisted));
    }

    static CompletableFuture<Void> writeStored(ServerLevel level, ChunkPos pos, Persisted persisted) {
        WorldCache world = cache(level);
        return world.write(pos, encodePersisted(persisted))
                .thenRunAsync(() -> world.storedWriteCompleted(pos.pack()), level.getServer());
    }
}
