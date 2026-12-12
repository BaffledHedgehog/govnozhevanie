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
        ServerChunkEvents.CHUNK_GENERATE.register(NetherRoofHoles::processChunk);
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> processChunk(level, chunk));
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            var pending=RETRY.get(level);
            if(pending!=null){pending.remove(chunk.getPos().pack());if(pending.isEmpty())RETRY.remove(level);}
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_LEVEL_TICK.register(NetherRoofHoles::retryBlockedChunks);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> RETRY.clear());
        NetherRoofDynamicTerrain.initialize();
    }

    private static final java.util.Map<ServerLevel, java.util.LinkedHashSet<Long>> RETRY = new java.util.HashMap<>();

    private static void retryBlockedChunks(ServerLevel level) {
        var pending = RETRY.get(level);
        if (pending == null || pending.isEmpty() || level.getGameTime() % 100 != 0) return;
        long key = pending.iterator().next();
        pending.remove(key);
        if (pending.isEmpty()) RETRY.remove(level);
        int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk != null) processChunk(level, chunk);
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

    /** Checks stable candidate identity and the loaded open shaft without loading chunks. */
    public static boolean isHole(ServerLevel level, int x, int z) {
        if (!level.dimension().equals(Level.NETHER)) return false;
        BlockPos expected = candidate(level, Math.floorDiv(x, NetherRoofHoleRules.CELL_BLOCKS),
                Math.floorDiv(z, NetherRoofHoleRules.CELL_BLOCKS));
        if (expected.getX() != x || expected.getZ() != z || !level.getWorldBorder().isWithinBounds(expected)) return false;
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return false;
        for (int y = NetherRoofHoleRules.SHAFT_MIN_Y; y < level.getMaxY(); y++)
            if (!chunk.getBlockState(new BlockPos(x, y, z)).isAir()) return false;
        return true;
    }

    public static boolean contains(ServerLevel level, BlockPos pos) {
        return pos.getY() >= NetherRoofHoleRules.SHAFT_MIN_Y && pos.getY() <= NetherRoofHoleRules.SHAFT_MAX_Y
                && isHole(level, pos.getX(), pos.getZ());
    }

    private static void processChunk(ServerLevel level, LevelChunk chunk) {
        if (PhantomTerrainSampler.isIsolated(level) || !level.dimension().equals(Level.NETHER)
                || Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(PROCESSED_V4))) return;
        int maxY = level.getMaxY();
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        var roofEntities = level.getEntities((Entity)null, new AABB(minX, 128, minZ, minX + 16, maxY, minZ + 16),
                entity -> entity.isAlive());
        // Heightmap gives the highest non-air block without scanning up to the build limit.
        boolean retry = false;
        for (int dx = 0; dx < 16; dx++) for (int dz = 0; dz < 16; dz++) {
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
            if (entityInGrowth) { retry = true; continue; }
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
                    chunk.setBlockState(new BlockPos(x, y, z), Blocks.BEDROCK.defaultBlockState(),
                            net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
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
            if (currentTop < targetSurface) retry = true;
        }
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
        if (retry) RETRY.computeIfAbsent(level, ignored -> new java.util.LinkedHashSet<>()).add(ChunkPos.pack(chunk.getPos().x(), chunk.getPos().z()));
        else {
            ((AttachmentTarget)chunk).setAttached(PROCESSED_V4, true);
            var pending = RETRY.get(level);
            if (pending != null) pending.remove(ChunkPos.pack(chunk.getPos().x(), chunk.getPos().z()));
        }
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
