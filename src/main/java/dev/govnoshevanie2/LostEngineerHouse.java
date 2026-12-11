package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mojang.datafixers.util.Either;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.TickTask;
import net.minecraft.util.RandomSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic Nether house placement and a bounded header-only backfill for existing regions. */
final class LostEngineerHouse {
    private static final int CELL_BLOCKS = 512;
    private static final int LEGACY_CELL_BLOCKS = 2048;
    private static final int CELL_CHUNKS = CELL_BLOCKS / 16;
    private static final int MAX_QUEUED = 16;
    private static final long PLACEMENT_INTERVAL_TICKS = 20;
    private static final Identifier TEMPLATE_ID = Govnoshevanie2.id("lost_engineer_house");
    private static final Pattern REGION_NAME = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final IdentityHashMap<ServerLevel, Map<Long, Placement>> PENDING = new IdentityHashMap<>();
    private static final ArrayDeque<Placement> PLACEMENTS = new ArrayDeque<>();
    private static final IdentityHashMap<ServerLevel, Backfill> BACKFILLS = new IdentityHashMap<>();
    private static final ThreadPoolExecutor REGION_WORKER = new ThreadPoolExecutor(1, 1, 0L,
            TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1), task -> {
        Thread thread = new Thread(task, "gv2-lost-engineer-house-backfill");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    }, new ThreadPoolExecutor.AbortPolicy());
    private static long nextPlacementTick;

    private LostEngineerHouse() {}

    static void initialize() {
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            if (!PhantomTerrainSampler.isIsolated(level) && level.dimension().equals(Level.NETHER)) placeCandidate(level, chunk.getPos());
        });
        ServerTickEvents.END_SERVER_TICK.register(LostEngineerHouse::tickPlacements);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            ServerLevel nether = server.getLevel(Level.NETHER);
            if (nether != null) startBackfill(nether);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (Backfill scan : BACKFILLS.values()) scan.cancel();
            BACKFILLS.clear();
            for (Placement placement : PLACEMENTS) placement.done.complete(false);
            PLACEMENTS.clear();
            PENDING.clear();
            REGION_WORKER.shutdownNow();
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            Backfill scan = BACKFILLS.remove(level);
            if (scan != null) scan.cancel();
            PLACEMENTS.removeIf(placement -> {
                if (placement.level != level) return false;
                placement.done.complete(false);
                return true;
            });
            PENDING.remove(level);
        });
    }

    private static void placeCandidate(ServerLevel level, ChunkPos loaded) {
        long cellX = Math.floorDiv(loaded.x(), CELL_CHUNKS);
        long cellZ = Math.floorDiv(loaded.z(), CELL_CHUNKS);
        BlockPos candidate = candidate(level.getSeed(), cellX, cellZ);
        if ((candidate.getX() >> 4) != loaded.x() || (candidate.getZ() >> 4) != loaded.z()) return;
        enqueue(level, cellX, cellZ, candidate.getX(), candidate.getZ(), placementSeed(level, cellX, cellZ));
    }

    private static CompletableFuture<Boolean> enqueue(ServerLevel level, long cellX, long cellZ,
                                                        int x, int z, long seed) {
        long cellKey = cellKey(cellX, cellZ);
        if (wasPlaced(level, cellX, cellZ)) return CompletableFuture.completedFuture(true);
        Map<Long, Placement> levelPending = PENDING.computeIfAbsent(level, ignored -> new HashMap<>());
        Placement existing = levelPending.get(cellKey);
        if (existing != null) return existing.done;
        if (PLACEMENTS.size() >= MAX_QUEUED) return null;
        Placement placement = new Placement(level, cellKey, cellX, cellZ, x, z, seed);
        levelPending.put(cellKey, placement);
        PLACEMENTS.addLast(placement);
        return placement.done;
    }

    private static void tickPlacements(MinecraftServer server) {
        if (server.getTickCount() < nextPlacementTick || PLACEMENTS.isEmpty()) return;
        Placement placement = PLACEMENTS.removeFirst();
        ServerLevel level = placement.level;
        try {
            if (!wasPlaced(level, placement.cellX, placement.cellZ)
                    && !place(level, placement.cellKey, placement.x, placement.z, placement.seed)) {
                throw new IllegalStateException("template placement returned false");
            }
            placement.done.complete(true);
        } catch (RuntimeException error) {
            placement.done.completeExceptionally(error);
            org.slf4j.LoggerFactory.getLogger(LostEngineerHouse.class)
                    .error("Cannot place lost engineer house in cell {}, {}", placement.cellX, placement.cellZ, error);
        } finally {
            Map<Long, Placement> current = PENDING.get(level);
            if (current != null) {
                current.remove(placement.cellKey, placement);
                if (current.isEmpty()) PENDING.remove(level);
            }
            nextPlacementTick = server.getTickCount() + PLACEMENT_INTERVAL_TICKS;
        }
    }

    private static void startBackfill(ServerLevel level) {
        Backfill scan = new Backfill(level);
        BACKFILLS.put(level, scan);
        try {
            scan.job = REGION_WORKER.submit(() -> scanExistingRegions(scan));
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            BACKFILLS.remove(level);
            org.slf4j.LoggerFactory.getLogger(LostEngineerHouse.class)
                    .warn("Lost engineer house region scan skipped: bounded worker is busy");
        }
    }

    private static void scanExistingRegions(Backfill scan) {
        Path directory = DimensionType.getStorageFolder(scan.level.dimension(),
                scan.level.getServer().getWorldPath(LevelResource.ROOT)).resolve("region");
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "r.*.*.mca")) {
            for (Path file : files) {
                if (scan.cancelled) return;
                Matcher name = REGION_NAME.matcher(file.getFileName().toString());
                if (!name.matches()) continue;
                int regionX, regionZ;
                try {
                    regionX = Integer.parseInt(name.group(1));
                    regionZ = Integer.parseInt(name.group(2));
                } catch (NumberFormatException ignored) { continue; }
                long cellX = regionX, cellZ = regionZ;
                BlockPos candidate = candidate(scan.level.getSeed(), cellX, cellZ);
                int chunkX = candidate.getX() >> 4, chunkZ = candidate.getZ() >> 4;
                if (Math.floorDiv(chunkX, 32) != regionX || Math.floorDiv(chunkZ, 32) != regionZ) continue;
                int localX = Math.floorMod(chunkX, 32), localZ = Math.floorMod(chunkZ, 32);
                if (!hasChunkHeaderEntry(file, localZ * 32 + localX)) continue;
                CompletableFuture<Boolean> result = queueFromBackfill(scan, cellX, cellZ, candidate);
                if (result == null) return;
                try { await(result, scan); }
                catch (ExecutionException error) {
                    org.slf4j.LoggerFactory.getLogger(LostEngineerHouse.class)
                            .warn("Existing lost engineer house candidate failed in cell {}, {}", cellX, cellZ, error.getCause());
                }
            }
        } catch (java.nio.file.NoSuchFileException absent) {
            // New worlds have no existing Nether regions to backfill.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception error) {
            if (!scan.cancelled) org.slf4j.LoggerFactory.getLogger(LostEngineerHouse.class)
                    .warn("Cannot scan existing Nether regions for lost engineer houses", error);
        } finally {
            MinecraftServer server = scan.level.getServer();
            server.schedule(new TickTask(server.getTickCount(), () -> BACKFILLS.remove(scan.level, scan)));
        }
    }

    /** Reads only the candidate chunk's location entry from the 4 KiB region header. */
    private static boolean hasChunkHeaderEntry(Path path, int chunkIndex) throws Exception {
        ByteBuffer slot = ByteBuffer.allocate(4);
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            long offset = (long) chunkIndex * 4;
            if (channel.size() < offset + Integer.BYTES) return false;
            while (slot.hasRemaining()) {
                int read = channel.read(slot, offset + slot.position());
                if (read < 0) return false;
            }
        }
        slot.flip();
        return slot.getInt() != 0;
    }

    /** The scanner has one outstanding candidate, so the queue remains bounded even during backfill. */
    private static CompletableFuture<Boolean> queueFromBackfill(Backfill scan, long cellX, long cellZ,
                                                                  BlockPos candidate) throws InterruptedException, ExecutionException {
        while (!scan.cancelled) {
            CompletableFuture<CompletableFuture<Boolean>> attempt = new CompletableFuture<>();
            MinecraftServer server = scan.level.getServer();
            server.schedule(new TickTask(server.getTickCount(), () -> attempt.complete(scan.cancelled ? null : enqueue(scan.level,
                    cellX, cellZ, candidate.getX(), candidate.getZ(), placementSeed(scan.level, cellX, cellZ)))));
            CompletableFuture<Boolean> accepted = await(attempt, scan);
            if (scan.cancelled) return null;
            if (accepted != null) return accepted;
            Thread.sleep(200);
        }
        return null;
    }

    private static <T> T await(CompletableFuture<T> future, Backfill scan)
            throws InterruptedException, ExecutionException {
        while (!scan.cancelled) {
            try { return future.get(1, TimeUnit.SECONDS); }
            catch (TimeoutException ignored) { }
        }
        return null;
    }

    static BlockPos candidate(long worldSeed, long cellX, long cellZ) {
        return candidate(worldSeed, cellX, cellZ, CELL_BLOCKS);
    }

    static boolean protectsRoofColumn(ServerLevel level, int x, int z) {
        for (var house : roofFootprints(level, x, z, x, z)) if (house.contains(x, z)) return true;
        return false;
    }

    static List<RoofFootprint> roofFootprints(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        var template = level.getServer().getStructureTemplateManager().get(TEMPLATE_ID).orElse(null);
        if (template == null) return List.of();
        var size = template.getSize();
        long seed = level.getSeed();
        var footprints = new ArrayList<RoofFootprint>();
        addCandidateFootprints(footprints, seed, CELL_BLOCKS, size.getX(), size.getZ(), minX, minZ, maxX, maxZ);
        addCandidateFootprints(footprints, seed, LEGACY_CELL_BLOCKS, size.getX(), size.getZ(), minX, minZ, maxX, maxZ);
        return footprints;
    }

    private static void addCandidateFootprints(List<RoofFootprint> footprints, long seed, int cellBlocks,
                                               int sizeX, int sizeZ, int minX, int minZ, int maxX, int maxZ) {
        long minCellX = Math.floorDiv((long)minX - sizeX + 1, cellBlocks);
        long maxCellX = Math.floorDiv((long)maxX, cellBlocks);
        long minCellZ = Math.floorDiv((long)minZ - sizeZ + 1, cellBlocks);
        long maxCellZ = Math.floorDiv((long)maxZ, cellBlocks);
        for (long cellX = minCellX; cellX <= maxCellX; cellX++) {
            for (long cellZ = minCellZ; cellZ <= maxCellZ; cellZ++) {
                BlockPos origin = candidate(seed, cellX, cellZ, cellBlocks);
                int houseMaxX = origin.getX() + sizeX - 1, houseMaxZ = origin.getZ() + sizeZ - 1;
                if (houseMaxX >= minX && origin.getX() <= maxX && houseMaxZ >= minZ && origin.getZ() <= maxZ)
                    footprints.add(new RoofFootprint(origin.getX(), origin.getZ(), houseMaxX, houseMaxZ));
            }
        }
    }

    record RoofFootprint(int minX, int minZ, int maxX, int maxZ) {
        boolean contains(int x, int z) { return x >= minX && x <= maxX && z >= minZ && z <= maxZ; }
    }

    private static BlockPos candidate(long worldSeed, long cellX, long cellZ, int cellBlocks) {
        long seed = worldSeed ^ mix(cellX * 0x9E3779B97F4A7C15L) ^ mix(cellZ * 0xC2B2AE3D27D4EB4FL);
        RandomSource random = RandomSource.create(mix(seed));
        return new BlockPos(Math.toIntExact(cellX * cellBlocks + random.nextInt(cellBlocks)), 0,
                Math.toIntExact(cellZ * cellBlocks + random.nextInt(cellBlocks)));
    }

    static boolean wasPlaced(ServerLevel level, long cellX, long cellZ) {
        return claims(level).placed.contains(cellKey(cellX, cellZ));
    }

    private static Claims claims(ServerLevel level) {
        Claims claims = level.getServer().overworld().getDataStorage().computeIfAbsent(Claims.TYPE);
        claims.migrate(level.getSeed());
        return claims;
    }

    private static long cellKey(long cellX, long cellZ) {
        return ChunkPos.pack(Math.toIntExact(cellX), Math.toIntExact(cellZ));
    }

    private static long placementSeed(ServerLevel level, long cellX, long cellZ) {
        return level.getSeed() ^ mix(cellX * 0x9E3779B97F4A7C15L) ^ mix(cellZ * 0xC2B2AE3D27D4EB4FL);
    }

    private static boolean place(ServerLevel level, long cellKey, int x, int z, long seed) {
        var template = level.getServer().getStructureTemplateManager().get(TEMPLATE_ID).orElse(null);
        if (template == null) return false;
        BlockPos origin = new BlockPos(x, 128 - template.getSize().getY(), z);
        BlockPos end = origin.offset(template.getSize()).offset(-1, -1, -1);
        // Bounded loads for this one footprint; candidate discovery itself never loads chunks.
        for (int cx = origin.getX() >> 4; cx <= end.getX() >> 4; cx++)
            for (int cz = origin.getZ() >> 4; cz <= end.getZ() >> 4; cz++) level.getChunk(cx, cz);
        var settings = new StructurePlaceSettings().setRotation(Rotation.NONE).setMirror(Mirror.NONE)
                .setIgnoreEntities(false).setKnownShape(true);
        if (!template.placeInWorld(level, origin, origin, settings, RandomSource.create(seed), 2)) return false;
        Claims claims = claims(level);
        claims.placed.add(cellKey);
        claims.setDirty();
        return true;
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static final class Placement {
        final ServerLevel level;
        final long cellKey, cellX, cellZ;
        final int x, z;
        final long seed;
        final CompletableFuture<Boolean> done = new CompletableFuture<>();
        Placement(ServerLevel level, long cellKey, long cellX, long cellZ, int x, int z, long seed) {
            this.level = level; this.cellKey = cellKey; this.cellX = cellX; this.cellZ = cellZ;
            this.x = x; this.z = z; this.seed = seed;
        }
    }

    private static final class Backfill {
        final ServerLevel level;
        volatile boolean cancelled;
        Future<?> job;
        Backfill(ServerLevel level) { this.level = level; }
        void cancel() { cancelled = true; if (job != null) job.cancel(true); }
    }

    static final class Claims extends SavedData {
        private static final Codec<Claims> REGIONS_CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.LONG.listOf().fieldOf("regions").forGetter(c -> List.copyOf(c.placed)),
                Codec.LONG.listOf().optionalFieldOf("legacy_cells", List.of()).forGetter(c -> List.copyOf(c.legacyCells))
        ).apply(instance, Claims::new));
        static final Codec<Claims> CODEC = Codec.either(REGIONS_CODEC, Codec.LONG.listOf()).xmap(
                saved -> saved.map(c -> c, legacy -> new Claims(List.of(), legacy)), Either::left);
        static final SavedDataType<Claims> TYPE = new SavedDataType<>(Govnoshevanie2.id("lost_engineer_house_claims"), Claims::new, CODEC, DataFixTypes.LEVEL);
        final Set<Long> placed = new HashSet<>();
        final Set<Long> legacyCells = new HashSet<>();
        Claims() {}
        Claims(List<Long> regions, List<Long> legacy) { placed.addAll(regions); legacyCells.addAll(legacy); }

        /** Old keys are 2048-block cells, so convert their actual house positions, never the numerical keys. */
        void migrate(long worldSeed) {
            if (legacyCells.isEmpty()) return;
            for (long cell : legacyCells) {
                BlockPos house = candidate(worldSeed, ChunkPos.getX(cell), ChunkPos.getZ(cell), LEGACY_CELL_BLOCKS);
                placed.add(cellKey(Math.floorDiv(house.getX(), CELL_BLOCKS), Math.floorDiv(house.getZ(), CELL_BLOCKS)));
            }
            legacyCells.clear();
            setDirty();
        }
    }
}
