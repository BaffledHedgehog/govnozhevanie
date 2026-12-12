package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Slow coherent motion for the Nether roof field, with server-thread-only world access. */
final class NetherRoofDynamicTerrain {
    private static final int COLUMNS = 256, UNOWNED = -1, SPIKE_FLAG = 1 << 30;
    private static final int SNAPSHOT_CHUNKS_PER_PHASE = 128, CORE_NEAREST_CHUNKS = 9;
    private static final int APPLY_COLUMNS_PER_TICK = 8192, APPLY_BUDGET_NANOS = 5_000_000;
    private static final AttachmentType<OwnedColumns> OWNERSHIP = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nether_roof_owned_columns"), Codec.list(Codec.INT)
                    .xmap(OwnedColumns::new, OwnedColumns::toList));
    private static final Map<ServerLevel, Map<Long, LevelChunk>> LOADED = new HashMap<>();
    private static final Map<ServerLevel,java.util.LinkedHashSet<Entity>> ENTITY_REPAIRS=new HashMap<>();
    private static final AtomicReference<Work> PENDING = new AtomicReference<>();
    private static final AtomicBoolean WORKER_RUNNING = new AtomicBoolean();
    private static volatile Result READY;
    private static ExecutorService worker;
    private static ApplyState applying;
    private static int roundRobinCursor;

    private NetherRoofDynamicTerrain() {}

    static void initialize() {
        worker = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "gv2-nether-roof-terrain");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            if (level.dimension().equals(Level.NETHER) && !PhantomTerrainSampler.isIsolated(level))
                LOADED.computeIfAbsent(level, ignored -> new HashMap<>()).put(key(chunk), chunk);
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            if (!level.dimension().equals(Level.NETHER)) return;
            Map<Long, LevelChunk> chunks = LOADED.get(level);
            if (chunks != null) {
                chunks.remove(key(chunk));
                if (chunks.isEmpty()) LOADED.remove(level);
            }
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (level.dimension().equals(Level.NETHER) && !PhantomTerrainSampler.isIsolated(level)
                    &&entity.getBoundingBox().maxY>128)
                ENTITY_REPAIRS.computeIfAbsent(level,ignored->new java.util.LinkedHashSet<>()).add(entity);
        });
        ServerTickEvents.END_LEVEL_TICK.register(level->{
            var queued=ENTITY_REPAIRS.get(level);
            if(queued!=null){
                long until=System.nanoTime()+1_000_000;int count=0;
                while(!queued.isEmpty()&&count++<64&&System.nanoTime()<until){
                    Entity entity=queued.removeFirst();
                    if(entity.level()==level&&entity.isAlive()&&!entity.isRemoved())repairLoadedEntity(level,entity.getRootVehicle());
                }
                if(queued.isEmpty())ENTITY_REPAIRS.remove(level);
            }
            tick(level);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            LOADED.clear();ENTITY_REPAIRS.clear(); applying = null; READY = null; PENDING.set(null); roundRobinCursor = 0;
            if (worker != null) worker.shutdownNow();
            worker = null; WORKER_RUNNING.set(false);
        });
    }

    /** Seed persistent ownership only for columns filled by the initial empty-column pass. */
    static void markInitial(LevelChunk chunk, int x, int z, int top, boolean spike) {
        OwnedColumns owners = ((AttachmentTarget)chunk).getAttachedOrCreate(OWNERSHIP, OwnedColumns::new);
        owners.tops[index(x, z)] = spike ? SPIKE_FLAG | top : top;
    }

    /** The shaft no longer belongs to the terrain controller after it is cleared. */
    static void clearOwnership(LevelChunk chunk, int x, int z) {
        OwnedColumns owners = ((AttachmentTarget)chunk).getAttached(OWNERSHIP);
        if (owners != null) owners.tops[index(x, z)] = UNOWNED;
    }

    /** Persisted current roof height, including partially completed initial fill. */
    static int ownedTop(LevelChunk chunk, int x, int z) {
        OwnedColumns owners = ((AttachmentTarget)chunk).getAttached(OWNERSHIP);
        if (owners == null) return UNOWNED;
        int value = owners.tops[index(x, z)];
        return value < 0 ? UNOWNED : value & ~SPIKE_FLAG;
    }

    private static long key(LevelChunk chunk) {
        return ChunkPos.pack(chunk.getPos().x(), chunk.getPos().z());
    }

    private static void tick(ServerLevel level) {
        if (!level.dimension().equals(Level.NETHER) || PhantomTerrainSampler.isIsolated(level)) return;
        if (Math.floorMod(level.getServer().overworld().getGameTime(), 5L) == 0L) {
            // Recover only the bounded live player list, so an entity missed
            // during a column update cannot remain inside newly raised terrain.
            for (ServerPlayer player : level.players())
                if (player.isAlive() && !player.isSpectator()
                        && Math.max(player.getY(), player.getRootVehicle().getY()) >= 128.0)
                    repairLoadedEntity(level, player.getRootVehicle());
        }
        if (level.players().stream().noneMatch(player -> player.isAlive() && !player.isSpectator()
                && Math.max(player.getY(), player.getRootVehicle().getY()) >= 128)) {
            // Discard ready/in-flight phases too: nobody below the roof should
            // keep background motion or allow a final queued rise above them.
            applying = null; READY = null; PENDING.set(null);
            return;
        }
        long worldTime = level.getServer().overworld().getGameTime();
        long phase = worldTime / 5L;
        if (Math.floorMod(worldTime, 5L) == 0) {
            Result result = READY;
            if (result != null && result.phase <= phase && phase - result.phase <= 1) {
                READY = null;
                applying = new ApplyState(result);
            }
        }
        if (applying != null && applying.result.phase <= phase && phase - applying.result.phase <= 1)
            applyBatch(level, applying);
        else if (applying != null) applying = null;
        // Snapshot after applying the previous phase. Taking the old heights
        // first makes the next result stale and skips every other rising step.
        if (Math.floorMod(worldTime, 5L) == 0) submitNearest(level, phase);
    }

    private static void submitNearest(ServerLevel level, long phase) {
        Map<Long, LevelChunk> chunks = LOADED.get(level);
        if (chunks == null || chunks.isEmpty() || worker == null) return;
        var players = level.players().stream().filter(player -> player.isAlive() && !player.isSpectator()
                && Math.max(player.getY(), player.getRootVehicle().getY()) >= 128).toList();
        if (players.isEmpty()) return;
        var candidates = new ArrayList<ChunkDistance>();
        for (LevelChunk chunk : chunks.values()) {
            if (level.getChunkSource().getChunkNow(chunk.getPos().x(), chunk.getPos().z()) != chunk) continue;
            double cx = chunk.getPos().getMinBlockX() + 8.0, cz = chunk.getPos().getMinBlockZ() + 8.0;
            double nearestDistance = Double.POSITIVE_INFINITY;
            for (var player : players) {
                double dx = cx - player.getX(), dz = cz - player.getZ();
                double distance = dx * dx + dz * dz;
                if (distance < nearestDistance) nearestDistance = distance;
            }
            if (nearestDistance <= 128.0 * 128.0) candidates.add(new ChunkDistance(chunk, nearestDistance));
        }
        if (candidates.isEmpty()) return;
        candidates.sort(Comparator.comparingDouble(ChunkDistance::distance));
        var selected = new ArrayList<WorkChunk>(Math.min(candidates.size(), SNAPSHOT_CHUNKS_PER_PHASE));
        int core = Math.min(CORE_NEAREST_CHUNKS, candidates.size());
        for (int i = 0; i < core; i++) addSnapshot(candidates.get(i).chunk, selected);
        int farther = candidates.size() - core;
        if (farther > 0) {
            int count = Math.min(farther, SNAPSHOT_CHUNKS_PER_PHASE - core);
            int start = roundRobinCursor % farther;
            for (int i = 0; i < count; i++) addSnapshot(candidates.get(core + (start + i) % farther).chunk, selected);
            roundRobinCursor = (start + count) % farther;
        }
        if (selected.isEmpty()) return;
        PENDING.set(new Work(level.getSeed(), level.getMaxY(), phase, List.copyOf(selected)));
        startWorker();
    }

    private static void addSnapshot(LevelChunk chunk, List<WorkChunk> selected) {
        OwnedColumns owners = ((AttachmentTarget)chunk).getAttached(OWNERSHIP);
        if (owners != null) selected.add(new WorkChunk(chunk.getPos().x(), chunk.getPos().z(), owners.tops.clone()));
    }

    /** Entity-load repair is event bounded; no global tick entity scan is used. */
    static void repairLoadedEntity(ServerLevel level, Entity root) {
        if (root == null || root.level()!=level || root.isRemoved() || !root.isAlive()) return;
        AABB box = root.getBoundingBox();
        if (box.maxY <= 128) return;
        int minX = (int)Math.floor(box.minX), maxX = (int)Math.floor(Math.nextDown(box.maxX));
        int minZ = (int)Math.floor(box.minZ), maxZ = (int)Math.floor(Math.nextDown(box.maxZ));
        int highest = -1;
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            OwnedColumns owners = ((AttachmentTarget)chunk).getAttached(OWNERSHIP);
            if (owners == null) continue;
            int top = owners.tops[index(x, z)] & ~SPIKE_FLAG;
            if (top >= 128 && box.minY < top + 1.0 - 1.0e-4 && box.maxY > top
                    && chunk.getBlockState(new BlockPos(x, top, z)).is(Blocks.BEDROCK))
                highest = Math.max(highest, top);
        }
        if (highest < 128) return;
        relocateAboveSurface(level, root, highest);
    }

    static boolean liftForInitialTerrain(ServerLevel level, Entity entity, int surface) {
        Entity root = entity.getRootVehicle();
        if (root == null || !root.isAlive()) return false;
        AABB box = root.getBoundingBox();
        if (box.maxY <= 128 || box.minY >= surface + 1.0 - 1.0e-4) return true;
        return relocateAboveSurface(level, root, surface);
    }

    private static boolean relocateAboveSurface(ServerLevel level, Entity root, int surface) {
        AABB box = root.getBoundingBox();
        double targetX = root.getX(), targetZ = root.getZ();
        double targetY = root.getY() + (surface + 1.0 - box.minY);
        if (targetY + (box.maxY - box.minY) >= level.getMaxY()) {
            int[] landing = nearbyLowLanding(level, root.getX(), root.getZ(), box.maxY - box.minY);
            if (landing == null) return false;
            targetX = landing[0] + 0.5; targetZ = landing[1] + 0.5; targetY = landing[2] + 1.0;
        }
        // A carried chest or a neighboring crest can still occupy the first
        // landing above bedrock. Find headroom before rejecting the rescue.
        double firstY = targetY;
        while (!safeEntityTreeDestination(level, root, targetX, targetY, targetZ)) {
            if (targetY - firstY >= 32 || targetY + (box.maxY - box.minY) + 1 >= level.getMaxY()) {
                int[] landing = nearbyLowLanding(level, root.getX(), root.getZ(), box.maxY - box.minY);
                if (landing == null) return false;
                targetX = landing[0] + .5; targetZ = landing[1] + .5; targetY = landing[2] + 1.0;
                if (!safeEntityTreeDestination(level, root, targetX, targetY, targetZ)) return false;
                break;
            }
            targetY++;
        }
        if (root instanceof ServerPlayer player)
            return player.teleportTo(level, targetX, targetY, targetZ, java.util.Set.of(),
                    player.getYRot(), player.getXRot(), true);
        else root.setPos(targetX, targetY, targetZ);
        return true;
    }

    private static boolean safeEntityTreeDestination(ServerLevel level, Entity root, double x, double y, double z) {
        double dx = x - root.getX(), dy = y - root.getY(), dz = z - root.getZ();
        var pending = new ArrayDeque<Entity>(); pending.add(root);
        while (!pending.isEmpty()) {
            Entity member = pending.removeFirst();
            pending.addAll(member.getPassengers());
            AABB target = member.getBoundingBox().move(dx, dy, dz);
            if (target.minY < level.getMinY() || target.maxY >= level.getMaxY()) return false;
            int minChunkX = (int)Math.floor(target.minX) >> 4;
            int maxChunkX = (int)Math.floor(Math.nextDown(target.maxX)) >> 4;
            int minChunkZ = (int)Math.floor(target.minZ) >> 4;
            int maxChunkZ = (int)Math.floor(Math.nextDown(target.maxZ)) >> 4;
            for (int cx = minChunkX; cx <= maxChunkX; cx++) for (int cz = minChunkZ; cz <= maxChunkZ; cz++)
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
            if (!LoadedCollisionView.isClear(level,member,target)) return false;
        }
        return true;
    }

    private static int[] nearbyLowLanding(ServerLevel level, double centerX, double centerZ, double entityHeight) {
        int originX = (int)Math.floor(centerX), originZ = (int)Math.floor(centerZ);
        int[] best = null; double bestDistance = Double.POSITIVE_INFINITY;
        for (int radius = 1; radius <= 16; radius++) for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                int x = originX + dx, z = originZ + dz;
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) continue;
                int top;
                OwnedColumns owners = ((AttachmentTarget)chunk).getAttached(OWNERSHIP);
                int code = owners == null ? UNOWNED : owners.tops[index(x, z)];
                if (code >= 128 && (code & SPIKE_FLAG) == 0) top = code;
                else {
                    top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
                    if (top < 127 || !chunk.getBlockState(new BlockPos(x, top, z)).is(Blocks.BEDROCK)) continue;
                }
                if (top + 1 + entityHeight >= level.getMaxY()) continue;
                boolean clear = true;
                for (int y = top + 1; y <= top + Math.ceil(entityHeight); y++)
                    if (!chunk.getBlockState(new BlockPos(x, y, z)).isAir()) { clear = false; break; }
                if (!clear) continue;
                double distance = (x + 0.5 - centerX) * (x + 0.5 - centerX)
                        + (z + 0.5 - centerZ) * (z + 0.5 - centerZ);
                if (distance < bestDistance) { bestDistance = distance; best = new int[]{x, z, top}; }
            }
        return best;
    }

    private static void startWorker() {
        ExecutorService executor = worker;
        if (executor == null || !WORKER_RUNNING.compareAndSet(false, true)) return;
        try {
            executor.execute(() -> {
                try {
                    Work work;
                    while ((work = PENDING.getAndSet(null)) != null) READY = compute(work);
                } finally {
                    WORKER_RUNNING.set(false);
                    if (PENDING.get() != null) startWorker();
                }
            });
        } catch (RejectedExecutionException stopped) {
            WORKER_RUNNING.set(false);
        }
    }

    /** Pure worker computation over copied primitive data only. */
    private static Result compute(Work work) {
        var results = new ArrayList<ChunkResult>(work.chunks.size());
        for (WorkChunk chunk : work.chunks) {
            int[] targets = chunk.ownedTops.clone();
            for (int index = 0; index < COLUMNS; index++) {
                int ownedTop = chunk.ownedTops[index];
                if (ownedTop < 128 || (ownedTop & SPIKE_FLAG) != 0) continue;
                int oldTop = ownedTop;
                int x = (chunk.chunkX << 4) + (index >> 4), z = (chunk.chunkZ << 4) + (index & 15);
                int fixedTop = NetherRoofTerrainRules.surfaceY(work.seed, x, z, work.maxY);
                int target = NetherRoofTerrainRules.dynamicSurfaceY(work.seed, x, z, work.phase, work.maxY, fixedTop);
                targets[index] = Math.max(oldTop - 1, Math.min(oldTop + 1, target));
            }
            results.add(new ChunkResult(chunk.chunkX, chunk.chunkZ, chunk.ownedTops, targets));
        }
        return new Result(work.phase, List.copyOf(results));
    }

    private static void applyBatch(ServerLevel level, ApplyState state) {
        Result result = state.result;
        int applied = 0;
        long start = System.nanoTime();
        while (state.chunkIndex < result.chunks.size() && applied < APPLY_COLUMNS_PER_TICK
                && System.nanoTime() - start < APPLY_BUDGET_NANOS) {
            ChunkResult chunkResult = result.chunks.get(state.chunkIndex);
            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkResult.chunkX, chunkResult.chunkZ);
            if (chunk == null) { state.nextChunk(); continue; }
            OwnedColumns owners = ((AttachmentTarget)chunk).getAttached(OWNERSHIP);
            if (owners == null || state.cursor >= COLUMNS) { state.nextChunk(); continue; }
            int i = state.cursor++;
            int ownerCode = owners.tops[i], targetCode = chunkResult.targets[i];
            if (ownerCode != chunkResult.baseTops[i] || ownerCode < 128 || (ownerCode & SPIKE_FLAG) != 0) continue;
            int oldTop = ownerCode, target = targetCode;
            int x = (chunkResult.chunkX << 4) + (i >> 4), z = (chunkResult.chunkZ << 4) + (i & 15);
            BlockPos oldPos = new BlockPos(x, oldTop, z);
            if (!chunk.getBlockState(oldPos).is(Blocks.BEDROCK)) {
                owners.tops[i] = UNOWNED; chunk.markUnsaved(); continue;
            }
            if (target > oldTop) {
                if (target != oldTop + 1 || !NetherRoofDisplacement.raise(level, chunk, x, z, oldTop, target)) continue;
                if (!chunk.getBlockState(new BlockPos(x, target, z)).is(Blocks.BEDROCK)) continue;
            } else {
                if (target != oldTop - 1 || !NetherRoofDisplacement.lower(level, chunk, x, z, oldTop, target)) continue;
            }
            owners.tops[i] = target;
            chunk.markUnsaved(); applied++;
        }
        if (state.chunkIndex >= result.chunks.size()) applying = null;
    }

    private static int index(int x, int z) { return (x & 15) * 16 + (z & 15); }

    private static final class OwnedColumns {
        final int[] tops;
        OwnedColumns() { tops = new int[COLUMNS]; java.util.Arrays.fill(tops, UNOWNED); }
        OwnedColumns(List<Integer> values) {
            this();
            if (values.size() == COLUMNS) for (int i = 0; i < COLUMNS; i++) tops[i] = values.get(i);
        }
        List<Integer> toList() {
            var values = new ArrayList<Integer>(COLUMNS);
            for (int top : tops) values.add(top);
            return List.copyOf(values);
        }
    }

    private record ChunkDistance(LevelChunk chunk, double distance) {}
    private record WorkChunk(int chunkX, int chunkZ, int[] ownedTops) {}
    private record Work(long seed, int maxY, long phase, List<WorkChunk> chunks) {}
    private record ChunkResult(int chunkX, int chunkZ, int[] baseTops, int[] targets) {}
    private record Result(long phase, List<ChunkResult> chunks) {}
    private static final class ApplyState {
        final Result result; int chunkIndex, cursor;
        ApplyState(Result result) { this.result = result; }
        void nextChunk() { chunkIndex++; cursor = 0; }
    }
}
