package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;

/** Incremental 26-neighbour flood fill. Mixed natural ores belong to the same component. */
public final class OrePatch {
    public static final int MIN_SIZE = 8;
    private static final int MAX_SIZE = 65536;
    public enum Status { MORE, READY, TOO_SMALL, UNLOADED, TOO_LARGE, CHANGED }
    private final ServerLevel level;
    private final boolean minimumOnly;
    private final LongOpenHashSet seen = new LongOpenHashSet();
    private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    private final Long2ObjectOpenHashMap<ChunkSnapshot> chunks = new Long2ObjectOpenHashMap<>();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    public final LongArrayList positions = new LongArrayList();
    private boolean unloaded;

    public OrePatch(ServerLevel level, BlockPos start, boolean minimumOnly) {
        this.level = level;
        this.minimumOnly = minimumOnly;
        var chunk = level.getChunkSource().getChunkNow(start.getX() >> 4, start.getZ() >> 4);
        if (chunk == null) unloaded = true;
        else {
            remember(start.getX() >> 4, start.getZ() >> 4, chunk);
            if (OreOrigins.isNatural(chunk, start, chunk.getBlockState(start))) add(start.asLong());
        }
    }

    private void add(long packed) { seen.add(packed); queue.enqueue(packed); positions.add(packed); }

    /** Validates all chunk observations without loading or creating attachment data. */
    public Status validate() {
        for (Long2ObjectMap.Entry<ChunkSnapshot> entry : chunks.long2ObjectEntrySet()) {
            long key = entry.getLongKey();
            int chunkX = (int)(key >> 32);
            int chunkZ = (int)key;
            LevelChunk current = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            if (current == null) return Status.UNLOADED;
            ChunkSnapshot snapshot = entry.getValue();
            if (current != snapshot.chunk || OreOrigins.revision(current) != snapshot.revision) return Status.CHANGED;
        }
        return Status.READY;
    }

    public Status step(int budget) {
        Status snapshotStatus = validate();
        if (snapshotStatus != Status.READY) return snapshotStatus;
        while (budget-- > 0 && !queue.isEmpty()) {
            var base = BlockPos.of(queue.dequeueLong());
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                if ((dx | dy | dz) == 0) continue;
                probe.set(base.getX() + dx, base.getY() + dy, base.getZ() + dz);
                if (level.isOutsideBuildHeight(probe) || !level.getWorldBorder().isWithinBounds(probe)) continue;
                long packed = probe.asLong();
                if (seen.contains(packed)) continue;
                var chunk = level.getChunkSource().getChunkNow(probe.getX() >> 4, probe.getZ() >> 4);
                if (chunk == null) { unloaded = true; continue; }
                if (!remember(probe.getX() >> 4, probe.getZ() >> 4, chunk)) return Status.CHANGED;
                var state = chunk.getBlockState(probe);
                if (!OreOrigins.isNatural(chunk, probe, state)) continue;
                add(packed);
                if (minimumOnly && positions.size() >= MIN_SIZE) return Status.READY;
                if (positions.size() >= MAX_SIZE) return Status.TOO_LARGE;
            }
        }
        if (!queue.isEmpty()) return Status.MORE;
        if (unloaded) return Status.UNLOADED;
        return positions.size() >= MIN_SIZE ? Status.READY : Status.TOO_SMALL;
    }

    public static Status placement(ServerLevel level, BlockPos start) {
        return new OrePatch(level, start, true).step(MIN_SIZE);
    }

    private boolean remember(int chunkX, int chunkZ, LevelChunk chunk) {
        long key = chunkKey(chunkX, chunkZ);
        ChunkSnapshot previous = chunks.get(key);
        if (previous == null) {
            chunks.put(key, new ChunkSnapshot(chunk, OreOrigins.revision(chunk)));
            return true;
        }
        return previous.chunk == chunk && previous.revision == OreOrigins.revision(chunk);
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return ((long)chunkX << 32) | (chunkZ & 0xFFFF_FFFFL);
    }

    private record ChunkSnapshot(LevelChunk chunk, long revision) {}
}
