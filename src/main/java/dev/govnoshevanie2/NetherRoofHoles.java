package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.List;
import java.util.Optional;

/** Deterministic Nether roof shafts, added on generation or the first loaded visit to an old candidate chunk. */
public final class NetherRoofHoles {
    private static final AttachmentType<Boolean> PROCESSED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nether_roof_terrain_v3"), Codec.BOOL);
    private static final AttachmentType<Boolean> PROCESSED_V4 = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nether_roof_terrain_v4"), Codec.BOOL);
    private static final AttachmentType<Boolean> PROCESSED_V2 = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nether_roof_terrain_v2"), Codec.BOOL);
    private static final AttachmentType<Boolean> LEGACY_PROCESSED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nether_roof_holes_v1"), Codec.BOOL);

    private NetherRoofHoles() {}

    public static void initialize() {
        NetherRoofDisplacement.initialize();
        ServerChunkEvents.CHUNK_GENERATE.register(NetherRoofHoles::queueChunk);
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> queueChunk(level, chunk));
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            var pending=RETRY.get(level);
            if(pending!=null){pending.remove(chunk.getPos().pack());if(pending.isEmpty())RETRY.remove(level);}
            var queued=PENDING.get(level);
            if(queued!=null){queued.remove(chunk.getPos().pack());if(queued.isEmpty())PENDING.remove(level);}
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_LEVEL_TICK.register(NetherRoofHoles::retryBlockedChunks);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_LEVEL_TICK.register(NetherRoofHoles::processPending);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {RETRY.clear();PENDING.clear();STARTUP_RETRY_AT.clear();STARTUP_MAINTENANCE_AT.clear();});
        NetherRoofDynamicTerrain.initialize();
    }

    private static final java.util.Map<ServerLevel, java.util.LinkedHashSet<Long>> RETRY = new java.util.HashMap<>();
    private static final java.util.Map<ServerLevel, java.util.LinkedHashMap<Long, Fill>> PENDING = new java.util.HashMap<>();
    private static final java.util.Map<ServerLevel, Long> STARTUP_RETRY_AT = new java.util.IdentityHashMap<>();
    private static final java.util.Map<ServerLevel, Long> STARTUP_MAINTENANCE_AT = new java.util.IdentityHashMap<>();
    private static final long FILL_BUDGET_NANOS=2_000_000;
    private static final class Fill {
        final LevelChunk chunk;
        int cursor;
        boolean retry;
        Fill(LevelChunk chunk){this.chunk=chunk;}
    }

    private static void queueChunk(ServerLevel level,LevelChunk chunk) {
        if(PhantomTerrainSampler.isIsolated(level)||level.dimension()!=Level.NETHER
                ||Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(PROCESSED_V4)))return;
        var existing=PENDING.get(level);
        if(existing!=null&&existing.containsKey(chunk.getPos().pack()))return;
        // Chunk-load callbacks must never query collision or teleport entities:
        // C2ME has not completed this chunk's accessibility future yet.
        carveShaft(level,chunk);
        PENDING.computeIfAbsent(level,ignored->new java.util.LinkedHashMap<>())
                .computeIfAbsent(chunk.getPos().pack(),ignored->new Fill(chunk));
    }

    private static void processPending(ServerLevel level) {
        var queued=PENDING.get(level);
        if(queued==null||queued.isEmpty())return;
        long deadline=System.nanoTime()+FILL_BUDGET_NANOS;
        Fill selected=null;double nearest=Double.POSITIVE_INFINITY;
        // Direct lookups keep priority selection bounded, even with many forced
        // chunks. Every fourth tick advances the FIFO queue to prevent starvation.
        if(level.getGameTime()%4!=0)for(var player:level.players())if(!player.isSpectator()&&player.getY()>=128){
            int cx=player.blockPosition().getX()>>4,cz=player.blockPosition().getZ()>>4;
            for(int ox=-1;ox<=1;ox++)for(int oz=-1;oz<=1;oz++){
                var fill=queued.get(ChunkPos.pack(cx+ox,cz+oz));
                if(fill==null)continue;
                double dx=player.getX()-(fill.chunk.getPos().getMinBlockX()+8);
                double dz=player.getZ()-(fill.chunk.getPos().getMinBlockZ()+8);
                double distance=dx*dx+dz*dz;
                if(selected==null||distance<nearest){selected=fill;nearest=distance;}
            }
        }
        if(selected==null)selected=queued.values().iterator().next();
        var chunk=selected.chunk;
        boolean finished=level.getChunkSource().getChunkNow(chunk.getPos().x(),chunk.getPos().z())!=chunk
                ||processChunk(level,chunk,selected,deadline);
        queued.remove(chunk.getPos().pack());
        if(!finished)queued.put(chunk.getPos().pack(),selected);
        if(queued.isEmpty())PENDING.remove(level);
    }

    /** Queue a loaded existing chunk for the normal bounded roof transaction. */
    static void prewarmExistingChunk(ServerLevel level, LevelChunk chunk) {
        var retry = RETRY.get(level);
        if (retry != null && retry.contains(chunk.getPos().pack())) return;
        queueChunk(level, chunk);
    }

    /** Retry only the startup window's already loaded center after neighbors arrive. */
    static void retryStartupChunk(ServerLevel level, LevelChunk chunk) {
        var retry = RETRY.get(level);
        long key = chunk.getPos().pack();
        if (retry == null || !retry.remove(key)) return;
        if (retry.isEmpty()) RETRY.remove(level);
        PENDING.computeIfAbsent(level, ignored -> new java.util.LinkedHashMap<>())
                .computeIfAbsent(key, ignored -> new Fill(chunk));
    }

    static boolean roofTerrainProcessed(LevelChunk chunk) {
        return Boolean.TRUE.equals(((AttachmentTarget) chunk).getAttached(PROCESSED_V4));
    }

    static void clearProcessedForStartupProbe(LevelChunk chunk) {
        ((AttachmentTarget) chunk).setAttached(PROCESSED_V4, false);
        chunk.markUnsaved();
    }

    static String startupRoofStage(ServerLevel level, net.minecraft.world.level.ChunkPos pos) {
        long key = pos.pack();
        var queued = PENDING.get(level);
        Fill fill = queued == null ? null : queued.get(key);
        if (fill != null) return "roof-fill-cursor-" + fill.cursor;
        var retry = RETRY.get(level);
        return retry != null && retry.contains(key) ? "roof-retry" : "roof-queue-wait";
    }

    /** Drives only queued existing-chunk work while DedicatedServer is in managedBlock startup. */
    static boolean pumpStartup(ServerLevel level, boolean drainingReleasedChunks) {
        long now = System.nanoTime();
        long nextRetry = STARTUP_RETRY_AT.getOrDefault(level, 0L);
        if (now >= nextRetry) {
            STARTUP_RETRY_AT.put(level, now + 5_000_000_000L);
            retryBlockedChunks(level, true);
        }
        // ServerChunkCache owns a separate main-thread executor for FULL chunk deliveries.
        // DedicatedServer.managedBlock only polls the server executor, so drain this queue
        // explicitly during pre-player startup as well as during normal chunk-source ticks.
        long taskDeadline = System.nanoTime() + FILL_BUDGET_NANOS;
        for (int tasks = 0; tasks < 16 && System.nanoTime() < taskDeadline
                && level.getChunkSource().pollTask(); tasks++) { }
        processPending(level);
        long maintenanceAt = STARTUP_MAINTENANCE_AT.getOrDefault(level, 0L);
        if (now >= maintenanceAt) {
            STARTUP_MAINTENANCE_AT.put(level, now + 50_000_000L);
            long deadline = now + FILL_BUDGET_NANOS;
            // false skips ServerChunkCache.tickChunks and ChunkMap.tick() simulation;
            // normal distance, POI, save-on-unload and unload maintenance still runs.
            level.getChunkSource().tick(() -> System.nanoTime() < deadline, false);
        }
        var queued = PENDING.get(level);
        var retry = RETRY.get(level);
        return drainingReleasedChunks || queued != null && !queued.isEmpty() || retry != null && !retry.isEmpty();
    }

    private static void retryBlockedChunks(ServerLevel level) {
        retryBlockedChunks(level, false);
    }

    private static void retryBlockedChunks(ServerLevel level, boolean startup) {
        var pending = RETRY.get(level);
        if (pending == null || pending.isEmpty() || !startup && level.getGameTime() % 100 != 0) return;
        long key = pending.iterator().next();
        pending.remove(key);
        if (pending.isEmpty()) RETRY.remove(level);
        int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk != null) PENDING.computeIfAbsent(level,ignored->new java.util.LinkedHashMap<>())
                .computeIfAbsent(key,ignored->new Fill(chunk));
    }

    /** Base deterministic candidate before house-footprint exclusion. */
    public static BlockPos candidate(long seed, long cellX, long cellZ) {
        return NetherRoofHoleRules.candidate(seed, cellX, cellZ);
    }

    /** Valid deterministic candidate for one cell, outside every current and legacy house footprint. */
    public static BlockPos candidate(ServerLevel level, long cellX, long cellZ) {
        long minX = Math.multiplyExact(cellX, NetherRoofHoleRules.CELL_BLOCKS);
        long minZ = Math.multiplyExact(cellZ, NetherRoofHoleRules.CELL_BLOCKS);
        int maxX = Math.toIntExact(minX + NetherRoofHoleRules.CELL_BLOCKS - 1L);
        int maxZ = Math.toIntExact(minZ + NetherRoofHoleRules.CELL_BLOCKS - 1L);
        int firstX = Math.toIntExact(minX), firstZ = Math.toIntExact(minZ);
        // The usual case checks only the house cells touching this one column.
        for (int attempt = 0; attempt < 256; attempt++) {
            BlockPos point = NetherRoofHoleRules.candidate(level.getSeed(), cellX, cellZ, attempt);
            if (!LostEngineerHouse.protectsRoofColumn(level, point.getX(), point.getZ())) return point;
        }
        // Scan rectangle edges instead of millions of coordinates in the pathological fallback.
        var houses=LostEngineerHouse.roofFootprints(level,firstX,firstZ,maxX,maxZ);
        var rows=new java.util.TreeSet<Integer>(); rows.add(firstZ);
        for(var house:houses) if(house.maxZ()<maxZ && house.maxZ()>=firstZ) rows.add(house.maxZ()+1);
        for(int z:rows){
            int x=firstX;
            while(x<=maxX){
                int next=x;
                for(var house:houses) if(house.contains(x,z)) next=Math.max(next,house.maxX()+1);
                if(next==x) return new BlockPos(x,NetherRoofHoleRules.SHAFT_MIN_Y,z);
                x=next;
            }
        }
        throw new IllegalStateException("No Nether roof shaft candidate outside engineer house footprints in cell "
                + cellX + "," + cellZ);
    }

    /** Nearest valid in-border shaft candidate; this method never loads or reads chunks. */
    public static Optional<BlockPos> nearest(ServerLevel level, BlockPos from) {
        var border = level.getWorldBorder();
        if(!level.dimension().equals(Level.NETHER) || !border.isWithinBounds(from)) return Optional.empty();
        long originCellX = Math.floorDiv(from.getX(), NetherRoofHoleRules.CELL_BLOCKS);
        long originCellZ = Math.floorDiv(from.getZ(), NetherRoofHoleRules.CELL_BLOCKS);
        long borderMinX = Math.floorDiv((long)Math.floor(border.getMinX()), NetherRoofHoleRules.CELL_BLOCKS);
        long borderMaxX = Math.floorDiv((long)Math.floor(border.getMaxX()), NetherRoofHoleRules.CELL_BLOCKS);
        long borderMinZ = Math.floorDiv((long)Math.floor(border.getMinZ()), NetherRoofHoleRules.CELL_BLOCKS);
        long borderMaxZ = Math.floorDiv((long)Math.floor(border.getMaxZ()), NetherRoofHoleRules.CELL_BLOCKS);
        BlockPos nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (long radius = 0; ; radius++) {
            long minCellX = Math.max(borderMinX, originCellX - radius);
            long maxCellX = Math.min(borderMaxX, originCellX + radius);
            long minCellZ = Math.max(borderMinZ, originCellZ - radius);
            long maxCellZ = Math.min(borderMaxZ, originCellZ + radius);
            for (long cellX = minCellX; cellX <= maxCellX; cellX++) {
                for (long cellZ = minCellZ; cellZ <= maxCellZ; cellZ++) {
                    if (radius != 0 && Math.abs(cellX - originCellX) != radius
                            && Math.abs(cellZ - originCellZ) != radius) continue;
                    BlockPos candidate = candidate(level, cellX, cellZ);
                    if (!border.isWithinBounds(candidate)) continue;
                    double dx = candidate.getX() - (double)from.getX();
                    double dz = candidate.getZ() - (double)from.getZ();
                    double distance = dx * dx + dz * dz;
                    if (distance < nearestDistance) {
                        nearest = new BlockPos(candidate.getX(), NetherRoofHoleRules.SHAFT_MAX_Y, candidate.getZ());
                        nearestDistance = distance;
                    }
                }
            }
            double outsideDistance = distanceToUnvisitedCells(from, minCellX, maxCellX, minCellZ, maxCellZ,
                    borderMinX, borderMaxX, borderMinZ, borderMaxZ);
            if (radius >= 2 && nearest != null && nearestDistance <= outsideDistance * outsideDistance)
                return Optional.of(nearest);
            if (minCellX == borderMinX && maxCellX == borderMaxX
                    && minCellZ == borderMinZ && maxCellZ == borderMaxZ)
                return Optional.ofNullable(nearest);
        }
    }

    /** Checks the original bedrock passage; player buildings above it do not revoke access. */
    public static boolean isHole(ServerLevel level, int x, int z) {
        if (!level.dimension().equals(Level.NETHER)) return false;
        BlockPos expected = candidate(level, Math.floorDiv(x, NetherRoofHoleRules.CELL_BLOCKS),
                Math.floorDiv(z, NetherRoofHoleRules.CELL_BLOCKS));
        if (expected.getX() != x || expected.getZ() != z || !level.getWorldBorder().isWithinBounds(expected)) return false;
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return false;
        for (int y = NetherRoofHoleRules.SHAFT_MIN_Y; y <= NetherRoofHoleRules.SHAFT_MAX_Y; y++)
            if (!chunk.getBlockState(new BlockPos(x, y, z)).isAir()) return false;
        return true;
    }

    public static boolean contains(ServerLevel level, BlockPos pos) {
        return pos.getY() >= NetherRoofHoleRules.SHAFT_MIN_Y && pos.getY() <= NetherRoofHoleRules.SHAFT_MAX_Y
                && isHole(level, pos.getX(), pos.getZ());
    }

    private static boolean processChunk(ServerLevel level, LevelChunk chunk, Fill fill,long deadline) {
        if (PhantomTerrainSampler.isIsolated(level) || !level.dimension().equals(Level.NETHER)
                || Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(PROCESSED_V4))) return true;
        int maxY = level.getMaxY();
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        var roofEntities = level.getEntities((Entity)null, new AABB(minX, 128, minZ, minX + 16, maxY, minZ + 16),
                entity -> entity.isAlive());
        // Heightmap gives the highest non-air block without scanning up to the build limit.
        for (;fill.cursor<256;fill.cursor++) {
            if(System.nanoTime()>=deadline){chunk.markUnsaved();return false;}
            int dx=fill.cursor>>4,dz=fill.cursor&15;
            int x = minX + dx, z = minZ + dz;
            int surface = NetherRoofTerrainRules.surfaceY(level.getSeed(), x, z, maxY);
            int existingTop = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, dx, dz);
            int targetSurface = surface;
            // Existing objects above the bedrock roof are moved one layer at a
            // time by the same transaction used for waves. Starting at Y127
            // fills above engineer-house roofs without replacing their blocks.
            boolean houseColumn = LostEngineerHouse.protectsRoofColumn(level, x, z);
            int currentTop = NetherRoofDynamicTerrain.ownedTop(chunk, x, z);
            boolean entityInGrowth = false;
            for (Entity entity : roofEntities) {
                AABB box = entity.getBoundingBox();
                if (box.maxX > x && box.minX < x + 1 && box.maxZ > z && box.minZ < z + 1
                        && box.maxY > 128 && box.minY <= targetSurface + 1.0
                        && !NetherRoofDynamicTerrain.liftForInitialTerrain(level, entity, targetSurface)) {
                    entityInGrowth = true; break;
                }
            }
            if (entityInGrowth) { fill.retry = true; continue; }
            boolean spike = NetherRoofTerrainRules.isSpikeColumn(level.getSeed(), x, z, maxY);
            if (currentTop >= 127 && !chunk.getBlockState(new BlockPos(x, currentTop, z)).is(Blocks.BEDROCK)) {
                NetherRoofDynamicTerrain.clearOwnership(chunk, x, z);
                currentTop = -1;
            }
            if (currentTop < 127) currentTop = initializeRoofBase(chunk, x, z, houseColumn,
                    spike);
            if (currentTop < 123) continue;
            boolean houseBase = currentTop == 127 && houseColumn
                    && !chunk.getBlockState(new BlockPos(x, currentTop, z)).is(Blocks.BEDROCK);
            if (!houseBase && !chunk.getBlockState(new BlockPos(x, currentTop, z)).is(Blocks.BEDROCK)) {
                NetherRoofDynamicTerrain.clearOwnership(chunk, x, z);
                continue;
            }
            if (!houseBase && existingTop <= currentTop) {
                // Empty columns retain the original bounded bulk fill path.
                for (int y = currentTop + 1; y <= targetSurface; y++)
                    // This now runs after chunk delivery, so use the level
                    // update path to synchronize client blocks and lighting.
                    level.setBlock(new BlockPos(x, y, z), Blocks.BEDROCK.defaultBlockState(),
                            net.minecraft.world.level.block.Block.UPDATE_CLIENTS
                                    |net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
                // A saved wave crest may already exceed the static baseline.
                // Never lower only its ownership while leaving bedrock above it.
                currentTop = Math.max(currentTop, targetSurface);
                NetherRoofDynamicTerrain.markInitial(chunk, x, z, currentTop,
                        spike);
                continue;
            }
            while (currentTop < targetSurface) {
                boolean raised = houseBase && currentTop == 127
                        ? NetherRoofDisplacement.raiseHouseRoof(level, chunk, x, z)
                        : NetherRoofDisplacement.raise(level, chunk, x, z, currentTop, currentTop + 1);
                if (!raised) break;
                currentTop++;
                houseBase = false;
                NetherRoofDynamicTerrain.markInitial(chunk, x, z, currentTop,
                        spike);
            }
            if (currentTop < targetSurface) fill.retry = true;
        }
        if (fill.retry) RETRY.computeIfAbsent(level, ignored -> new java.util.LinkedHashSet<>()).add(chunk.getPos().pack());
        else {
            ((AttachmentTarget)chunk).setAttached(PROCESSED_V4, true);
            // A fully matching roof can finish without any block edits. Its
            // persistent completion attachment must still reach native storage.
            chunk.markUnsaved();
            var pending = RETRY.get(level);
            if (pending != null) pending.remove(chunk.getPos().pack());
        }
        chunk.markUnsaved();
        return true;
    }

    private static void carveShaft(ServerLevel level,LevelChunk chunk) {
        int maxY=level.getMaxY();
        long cellX = Math.floorDiv(chunk.getPos().getMinBlockX(), NetherRoofHoleRules.CELL_BLOCKS);
        long cellZ = Math.floorDiv(chunk.getPos().getMinBlockZ(), NetherRoofHoleRules.CELL_BLOCKS);
        BlockPos candidate = candidate(level, cellX, cellZ);
        if ((candidate.getX() >> 4) == chunk.getPos().x() && (candidate.getZ() >> 4) == chunk.getPos().z()
                && level.getWorldBorder().isWithinBounds(candidate)) {
            var chunkAttachments = (AttachmentTarget)chunk;
            boolean previouslyProcessed = Boolean.TRUE.equals(chunkAttachments.getAttached(LEGACY_PROCESSED))
                    || Boolean.TRUE.equals(chunkAttachments.getAttached(PROCESSED_V2))
                    || Boolean.TRUE.equals(chunkAttachments.getAttached(PROCESSED));
            boolean hasBlockEntity = false;
            for (int y = NetherRoofHoleRules.SHAFT_MIN_Y; y < maxY; y++)
                if (chunk.getBlockState(new BlockPos(candidate.getX(), y, candidate.getZ())).hasBlockEntity()) {
                    hasBlockEntity = true; break;
                }
            if (!hasBlockEntity) for (int y = previouslyProcessed ? NetherRoofHoleRules.SHAFT_MAX_Y + 1
                    : NetherRoofHoleRules.SHAFT_MIN_Y; y < maxY; y++) {
                var pos = new BlockPos(candidate.getX(), y, candidate.getZ());
                if (!chunk.getBlockState(pos).isAir()) chunk.setBlockState(pos, Blocks.AIR.defaultBlockState(),
                        net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
            }
            NetherRoofDynamicTerrain.clearOwnership(chunk, candidate.getX(), candidate.getZ());
        }
        ((AttachmentTarget)chunk).setAttached(LEGACY_PROCESSED,true);
        chunk.markUnsaved();
    }

    /** Finds the surviving top roof layer, including old columns with a missing Y127 layer. */
    static int initializeRoofBase(LevelChunk chunk, int x, int z, boolean houseColumn, boolean spike) {
        // A house roof is the fixed support plane, even when native bedrock
        // survives immediately beneath it. Never push the house itself upward.
        if (houseColumn && !chunk.getBlockState(new BlockPos(x, 127, z)).is(Blocks.BEDROCK)) return 127;
        int top = -1;
        for (int y = 127; y >= 123; y--)
            if (chunk.getBlockState(new BlockPos(x, y, z)).is(Blocks.BEDROCK)) { top = y; break; }
        if (top < 0 && houseColumn) top = 127;
        if (top == 127 && chunk.getBlockState(new BlockPos(x, 127, z)).is(Blocks.BEDROCK))
            NetherRoofDynamicTerrain.markInitial(chunk, x, z, top, spike);
        return top;
    }

    private static boolean safe(BlockPos candidate, List<LostEngineerHouse.RoofFootprint> houses) {
        return !protectedByHouse(houses, candidate.getX(), candidate.getZ());
    }

    private static boolean protectedByHouse(List<LostEngineerHouse.RoofFootprint> houses, int x, int z) {
        for (var house : houses) if (house.contains(x, z)) return true;
        return false;
    }

    private static double distanceToUnvisitedCells(BlockPos from, long minX, long maxX, long minZ, long maxZ,
                                                   long borderMinX, long borderMaxX,
                                                   long borderMinZ, long borderMaxZ) {
        double distance = Double.POSITIVE_INFINITY;
        if (minX > borderMinX) distance = Math.min(distance,
                Math.abs(from.getX() - ((double)minX * NetherRoofHoleRules.CELL_BLOCKS - 1)));
        if (maxX < borderMaxX) distance = Math.min(distance,
                Math.abs(from.getX() - (double)(maxX + 1) * NetherRoofHoleRules.CELL_BLOCKS));
        if (minZ > borderMinZ) distance = Math.min(distance,
                Math.abs(from.getZ() - ((double)minZ * NetherRoofHoleRules.CELL_BLOCKS - 1)));
        if (maxZ < borderMaxZ) distance = Math.min(distance,
                Math.abs(from.getZ() - (double)(maxZ + 1) * NetherRoofHoleRules.CELL_BLOCKS));
        return distance;
    }
}
