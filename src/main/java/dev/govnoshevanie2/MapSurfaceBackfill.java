package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.material.MapColor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resumable low-rate pass over existing region records; it never creates or tickets chunks. */
public final class MapSurfaceBackfill {
    private static final int SAVE_VERSION = 2;
    private static final int HEADER_BYTES = 4096, CHUNKS_PER_REGION = 1024;
    private static final Pattern REGION_NAME = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final IdentityHashMap<ServerLevel, Runner> RUNNERS = new IdentityHashMap<>();
    private static final ThreadPoolExecutor PROFILE_WORKER = new ThreadPoolExecutor(1, 1, 0L,
            TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1), task -> {
        Thread thread = new Thread(task, "gv2-map-surface-profile");
        thread.setDaemon(true); thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    }, new ThreadPoolExecutor.AbortPolicy());
    /** A fair, bounded FIFO allows only one end-to-end pipeline across all dimensions. */
    private static final ArrayDeque<Runner> PROFILE_WAITING = new ArrayDeque<>();
    private static Runner ACTIVE_PROFILE;
    private static final Codec<Progress> PROGRESS_CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("version").forGetter(p -> SAVE_VERSION),
            Codec.STRING.listOf().optionalFieldOf("regions", List.of()).forGetter(p -> p.regions),
            Codec.INT.optionalFieldOf("region", 0).forGetter(p -> p.region),
            Codec.INT.optionalFieldOf("chunk", 0).forGetter(p -> p.chunk),
            Codec.BOOL.optionalFieldOf("complete", false).forGetter(p -> p.complete)
    ).apply(i, Progress::new));
    private static final SavedDataType<Progress> TYPE = new SavedDataType<>(
            Govnoshevanie2.id("map_surface_backfill"), Progress::new, PROGRESS_CODEC, DataFixTypes.LEVEL);

    private static final class Progress extends SavedData {
        int version;
        final List<String> regions;
        int region, chunk;
        boolean complete;
        Progress() { this(SAVE_VERSION, List.of(), 0, 0, false); }
        Progress(int version, List<String> regions, int region, int chunk, boolean complete) {
            this.version = version;
            this.regions = new ArrayList<>(regions); this.region = region; this.chunk = chunk; this.complete = complete;
        }
        void saveProgress() { setDirty(); }
    }

    private static final class RegionHeader {
        final Path path;
        final int x, z;
        final int[] locations;
        RegionHeader(Path path, int x, int z, int[] locations) {
            this.path = path; this.x = x; this.z = z; this.locations = locations;
        }
    }

    private static final class ProfileJob {
        final ChunkPos pos;
        final long revision;
        final Map<Integer, PalettedContainerRO<BlockState>> sections;
        final int[] firstAvailable;
        ProfileJob(ChunkPos pos, long revision, Map<Integer, PalettedContainerRO<BlockState>> sections,
                   int[] firstAvailable) {
            this.pos = pos; this.revision = revision; this.sections = sections; this.firstAvailable = firstAvailable;
        }
    }

    private static final class Runner {
        final ServerLevel level;
        final Progress progress;
        Path regionDirectory;
        RegionHeader header;
        CompletableFuture<List<String>> regionListRead;
        CompletableFuture<RegionHeader> headerRead;
        boolean busy;
        ChunkPos currentPos;
        long revision;
        int failures;
        long retryAtTick;
        long lastProgressSave;
        Runner(ServerLevel level) {
            this.level = level;
            this.progress = level.getDataStorage().computeIfAbsent(TYPE);
            if (progress.version != SAVE_VERSION) {
                progress.version = SAVE_VERSION; progress.regions.clear(); progress.region = progress.chunk = 0;
                progress.complete = false; progress.saveProgress();
            }
            regionDirectory = DimensionType.getStorageFolder(level.dimension(),
                    level.getServer().getWorldPath(LevelResource.ROOT)).resolve("region");
        }

        void tick() {
            if (progress.complete) { releaseProfileSlot(this); return; }
            if (level.getGameTime() < retryAtTick) return;
            if (progress.regions.isEmpty()) { enumerateRegions(); return; }
            if (progress.region >= progress.regions.size()) {
                progress.complete = true; progress.saveProgress();
                System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.INFO,
                        "Map surface backfill complete for " + level.dimension().identifier());
                return;
            }
            if (busy) return;
            if (header == null) {
                if (headerRead == null) readHeader();
                return;
            }
            while (progress.chunk < CHUNKS_PER_REGION && header.locations[progress.chunk] == 0) {
                progress.chunk++;
            }
            if (progress.chunk >= CHUNKS_PER_REGION) {
                progress.region++; progress.chunk = 0; header = null;
                progress.saveProgress();
                return;
            }
            int index = progress.chunk;
            ChunkPos pos = new ChunkPos(header.x * 32 + index % 32, header.z * 32 + index / 32);
            currentPos = pos; revision = 0;
            if (level.getChunkSource().getChunkNow(pos.x(), pos.z()) != null) {
                releaseProfileSlot(this);
                advanceChunk(); return;
            }
            if (!claimProfileSlot(this)) return;
            busy = true;
            long capturedRevision = revision;
            var registryAccess = level.registryAccess();
            var chunkMap = level.getChunkSource().chunkMap;
            int minY = level.getMinY(), height = level.getHeight();
            try {
                var profileFuture = MapSurfaceCache.readStored(level, pos).thenComposeAsync(stored -> {
                    if (stored != null && stored.isPresent()) {
                        var value = stored.get();
                        if (value.version() == MapSurfaceCache.VERSION && value.complete()
                                && value.columns().length == MapSurfaceCache.COLUMNS) return CompletableFuture.completedFuture(null);
                    }
                    // ChunkMap.read only schedules native region I/O; no chunk is requested or integrated.
                    return chunkMap.read(pos).thenApplyAsync(optional -> {
                        if (optional == null || optional.isEmpty()) return null;
                        CompoundTag root = optional.get();
                        if (!"minecraft:full".equals(root.getStringOr("Status", ""))) return null;
                        Map<Integer, PalettedContainerRO<BlockState>> decoded = decodeSections(root, registryAccess);
                        if (decoded == null) throw new IllegalArgumentException("Invalid block palette in " + pos);
                        int[] firstAvailable = decodeSurfaceHeightmap(root, decoded, minY, height);
                        return computeProfile(new ProfileJob(pos, capturedRevision, decoded, firstAvailable), minY, height);
                    }, PROFILE_WORKER);
                }, PROFILE_WORKER);
                profileFuture.whenCompleteAsync((columns, failure) -> {
                    if (RUNNERS.get(level) != this) { releaseProfileSlot(this); busy = false; return; }
                    if (failure != null) {
                        failed("pipeline at " + pos, failure);
                        return;
                    }
                    if (currentPos == null || !currentPos.equals(pos) || revision != capturedRevision
                            || level.getChunkSource().getChunkNow(pos.x(), pos.z()) != null || columns == null) {
                        releaseProfileSlot(this);
                        advanceChunk(); return;
                    }
                    MapSurfaceCache.writeStored(level, pos,
                            new MapSurfaceCache.Persisted(MapSurfaceCache.VERSION, true, columns))
                            .whenCompleteAsync((ignored, writeFailure) -> {
                        if (RUNNERS.get(level) != this) { releaseProfileSlot(this); busy = false; return; }
                        if (writeFailure != null) {
                            failed("sidecar write at " + pos, writeFailure);
                        } else { releaseProfileSlot(this); failures = 0; advanceChunk(); }
                    }, level.getServer());
                }, level.getServer());
            } catch (Throwable failure) {
                failed("scheduling at " + pos, failure);
            }
        }

        private void failed(String stage, Throwable error) {
            releaseProfileSlot(this);
            busy = false;
            failures++;
            retryAtTick = level.getGameTime() + Math.min(6000L, 20L << Math.min(failures, 8));
            // Preserve the cursor: an I/O failure must never mark an unprocessed chunk complete.
            System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.WARNING,
                    "Map surface backfill " + stage + " failed; retrying with backoff", rootCause(error));
        }

        private void enumerateRegions() {
            if (regionListRead != null) return;
            regionListRead = CompletableFuture.supplyAsync(() -> {
                try (var paths = Files.list(regionDirectory)) {
                    return paths.filter(path -> REGION_NAME.matcher(path.getFileName().toString()).matches())
                            .map(path -> path.getFileName().toString()).sorted().toList();
                } catch (java.nio.file.NoSuchFileException missing) { return List.<String>of(); }
                catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
            });
            regionListRead.whenCompleteAsync((names, failure) -> {
                regionListRead = null;
                if (RUNNERS.get(level) != this) return;
                if (failure != null) {
                    failed("region listing", failure);
                    return;
                }
                progress.regions.clear(); progress.regions.addAll(names);
                if (names.isEmpty()) progress.complete = true;
                progress.saveProgress();
            }, level.getServer());
        }

        private void readHeader() {
            String name = progress.regions.get(progress.region);
            Path file = regionDirectory.resolve(name);
            headerRead = CompletableFuture.supplyAsync(() -> readRegionHeader(file));
            headerRead.whenCompleteAsync((read, failure) -> {
                headerRead = null;
                if (RUNNERS.get(level) != this) return;
                if (failure != null) {
                    failed("region header " + name, failure); return;
                }
                header = read;
            }, level.getServer());
        }

        private RegionHeader readRegionHeader(Path path) {
            Matcher matcher = REGION_NAME.matcher(path.getFileName().toString());
            if (!matcher.matches()) return null;
            int rx = Integer.parseInt(matcher.group(1)), rz = Integer.parseInt(matcher.group(2));
            int[] locations = new int[CHUNKS_PER_REGION];
            ByteBuffer bytes = ByteBuffer.allocate(HEADER_BYTES);
            try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
                while (bytes.hasRemaining() && channel.read(bytes) >= 0) {}
                bytes.flip();
                for (int i = 0; i < locations.length && bytes.remaining() >= 4; i++) locations[i] = bytes.getInt();
                return new RegionHeader(path, rx, rz, locations);
            } catch (java.nio.file.NoSuchFileException missing) { return new RegionHeader(path, rx, rz, locations); }
            catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
        }

        private Map<Integer, PalettedContainerRO<BlockState>> decodeSections(CompoundTag root,
                                                                             net.minecraft.core.RegistryAccess registries) {
            var codec = PalettedContainerFactory.create(registries).blockStatesContainerCodec();
            Map<Integer, PalettedContainerRO<BlockState>> sections = new HashMap<>();
            ListTag list = root.getListOrEmpty("sections");
            for (int i = 0; i < list.size(); i++) {
                CompoundTag section = list.getCompound(i).orElse(null);
                if (section == null) continue;
                int sectionY = section.getByteOr("Y", (byte) 0);
                // Vanilla also stores light-only sections outside the block volume.
                // Absence of block_states denotes air, not a malformed palette.
                CompoundTag states = section.getCompound("block_states").orElse(null);
                if (states == null) continue;
                var decoded = codec.parse(NbtOps.INSTANCE, states).result().orElse(null);
                if (decoded == null) return null;
                sections.put(sectionY, decoded);
            }
            return sections;
        }

        private int[] decodeSurfaceHeightmap(CompoundTag root,
                                             Map<Integer, PalettedContainerRO<BlockState>> sections,
                                             int minY, int height) {
            long[] raw = root.getCompoundOrEmpty("Heightmaps")
                    .getLongArray(Heightmap.Types.WORLD_SURFACE.getSerializationKey()).orElse(null);
            if (raw != null) {
                try {
                    int bits = 32 - Integer.numberOfLeadingZeros(height);
                    var storage = new SimpleBitStorage(bits, 256, raw);
                    int[] starts = new int[256];
                    for (int i = 0; i < starts.length; i++) starts[i] = minY + storage.get(i);
                    return starts;
                } catch (IllegalArgumentException malformed) {
                    System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.WARNING,
                            "Map surface backfill ignored malformed world-surface heightmap");
                }
            }
            int highestSection = Integer.MIN_VALUE;
            for (var entry : sections.entrySet())
                if (entry.getValue().maybeHas(state -> !state.isAir())) highestSection = Math.max(highestSection, entry.getKey());
            int[] starts = new int[256];
            int top = highestSection == Integer.MIN_VALUE ? minY : Math.min(minY + height - 1, (highestSection << 4) + 15);
            for (int column = 0; column < starts.length; column++) {
                int x = column & 15, z = column >> 4, y = top;
                while (y >= minY && stateAt(sections, x, y, z).isAir()) y--;
                starts[column] = y < minY ? minY : y + 1;
            }
            return starts;
        }

        private static BlockState stateAt(Map<Integer, PalettedContainerRO<BlockState>> sections, int x, int y, int z) {
            var section = sections.get(y >> 4);
            return section == null ? Blocks.AIR.defaultBlockState() : section.get(x, y & 15, z);
        }

        private int[] computeProfile(ProfileJob job, int minY, int height) {
            LocalBlocks local = new LocalBlocks(job, minY, height);
            int[] columns = new int[256];
            for (int column = 0; column < columns.length; column++) columns[column] = computeColumn(local, column);
            try { Thread.sleep(1L); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            return columns;
        }

        private int computeColumn(LocalBlocks local, int column) {
            int x = column & 15, z = column >> 4;
            int y = Math.max(local.getMinY(), local.firstAvailable[column]);
            BlockState state = Blocks.AIR.defaultBlockState();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(local.chunkX + x, y, local.chunkZ + z);
            for (; y >= local.getMinY(); y--) {
                state = local.stateAt(x, y, z);
                pos.setY(y);
                if (state.getMapColor(local, pos) != MapColor.NONE) break;
            }
            if (y < local.getMinY()) { y = local.getMinY(); state = local.stateAt(x, y, z); }
            pos.setY(y);
            int depth = 0;
            if (!state.getFluidState().isEmpty()) {
                for (int below = y - 1; below >= local.getMinY()
                        && !local.stateAt(x, below, z).getFluidState().isEmpty(); below--) depth++;
                pos.setY(y);
                state = MapRaster.surfaceState(local, state, pos);
            }
            int color = state.getMapColor(local, pos).id & 63;
            int relativeHeight = Math.max(0, Math.min(4095, y - local.getMinY()));
            return color | (relativeHeight << 6) | (Math.min(depth, 4095) << 18);
        }

        private static final class LocalBlocks implements BlockGetter {
            final Map<Integer, PalettedContainerRO<BlockState>> sections;
            final int chunkX, chunkZ, minY, height;
            LocalBlocks(ProfileJob job, int minY, int height) {
                sections = job.sections; chunkX = job.pos.getMinBlockX(); chunkZ = job.pos.getMinBlockZ();
                this.minY = minY; this.height = height; firstAvailable = job.firstAvailable;
            }
            final int[] firstAvailable;
            BlockState stateAt(int x, int y, int z) {
                var section = sections.get(y >> 4);
                return section == null ? Blocks.AIR.defaultBlockState() : section.get(x, y & 15, z);
            }
            @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
            @Override public BlockState getBlockState(BlockPos pos) {
                int x = pos.getX() - chunkX, z = pos.getZ() - chunkZ;
                return x < 0 || x > 15 || z < 0 || z > 15 || pos.getY() < minY || pos.getY() >= minY + height
                        ? Blocks.AIR.defaultBlockState() : stateAt(x, pos.getY(), z);
            }
            @Override public net.minecraft.world.level.material.FluidState getFluidState(BlockPos pos) {
                return getBlockState(pos).getFluidState();
            }
            @Override public int getHeight() { return height; }
            @Override public int getMinY() { return minY; }
        }

        private void advanceChunk() {
            releaseProfileSlot(this);
            busy = false; failures = 0;
            currentPos = null; revision = 0;
            progress.chunk++;
            if (progress.chunk % 64 == 0 || System.nanoTime() - lastProgressSave > 30_000_000_000L) {
                progress.saveProgress(); lastProgressSave = System.nanoTime();
            }
        }

        void invalidate(ChunkPos pos) {
            if (currentPos != null && currentPos.equals(pos)) revision++;
        }
    }

    private MapSurfaceBackfill() {}

    static void initialize() {
        ServerLevelEvents.LOAD.register((server, level) -> RUNNERS.put(level, new Runner(level)));
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            Runner runner = RUNNERS.remove(level);
            if (runner != null) PROFILE_WAITING.remove(runner);
        });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> invalidate(level, chunk.getPos()));
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> invalidate(level, chunk.getPos()));
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            Runner runner = RUNNERS.get(level);
            if (runner != null) runner.tick();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> PROFILE_WORKER.shutdownNow());
    }

    static void changed(net.minecraft.world.level.chunk.LevelChunk chunk) {
        if (chunk.getLevel() instanceof ServerLevel level) invalidate(level, chunk.getPos());
    }

    private static void invalidate(ServerLevel level, ChunkPos pos) {
        Runner runner = RUNNERS.get(level);
        if (runner != null) runner.invalidate(pos);
    }

    private static boolean claimProfileSlot(Runner runner) {
        if (ACTIVE_PROFILE == runner) return true;
        if (!PROFILE_WAITING.contains(runner)) PROFILE_WAITING.addLast(runner);
        promoteProfileRunner();
        return ACTIVE_PROFILE == runner;
    }

    private static void releaseProfileSlot(Runner runner) {
        PROFILE_WAITING.remove(runner);
        if (ACTIVE_PROFILE == runner) {
            ACTIVE_PROFILE = null;
            promoteProfileRunner();
        }
    }

    private static void promoteProfileRunner() {
        while (ACTIVE_PROFILE == null && !PROFILE_WAITING.isEmpty()) {
            Runner next = PROFILE_WAITING.removeFirst();
            if (RUNNERS.get(next.level) == next) ACTIVE_PROFILE = next;
        }
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof CompletionException || cause instanceof java.util.concurrent.ExecutionException)
                && cause.getCause() != null) cause = cause.getCause();
        return cause;
    }
}
