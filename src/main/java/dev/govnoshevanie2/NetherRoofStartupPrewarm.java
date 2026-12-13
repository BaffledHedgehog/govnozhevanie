package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.TicketType;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.datafix.DataFixTypes;
import dev.govnoshevanie2.mixin.ChunkMapStartupUnloadAccess;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One-time, resumable static-roof upgrade of already stored Nether FULL chunks. */
public final class NetherRoofStartupPrewarm {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(
            "Govnoshevanie2/NetherRoofStartupPrewarm");
    private static final int VERSION = 1, HEADER_BYTES = 4096, REGION_CHUNKS = 1024;
    private static final int MAX_BATCH_CHUNKS = 32, WINDOW_CHUNKS = 9;
    private static final long CHUNK_DEADLINE_NANOS = TimeUnit.SECONDS.toNanos(60);
    private static final Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final TicketType TICKET = Registry.register(BuiltInRegistries.TICKET_TYPE,
            Govnoshevanie2.id("nether_roof_startup_prewarm"), new TicketType(TicketType.NO_TIMEOUT, TicketType.FLAG_LOADING));
    private static final Codec<Progress> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("version", VERSION).forGetter(p -> p.version),
            Codec.STRING.listOf().optionalFieldOf("regions", List.of()).forGetter(p -> p.regions),
            Codec.INT.optionalFieldOf("region", 0).forGetter(p -> p.region),
            Codec.INT.optionalFieldOf("chunk", 0).forGetter(p -> p.chunk),
            Codec.BOOL.optionalFieldOf("complete", false).forGetter(p -> p.complete)
    ).apply(i, Progress::new));
    private static final SavedDataType<Progress> TYPE = new SavedDataType<>(
            Govnoshevanie2.id("nether_roof_startup_prewarm"), Progress::new, CODEC, DataFixTypes.LEVEL);
    private static Runner runner;

    private NetherRoofStartupPrewarm() {}

    static void initialize() {
        ServerLevelEvents.LOAD.register((server, level) -> {
            if (level.dimension() == Level.NETHER) runner = new Runner(level);
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            if (runner != null && runner.level == level) { runner.releaseTickets(); runner = null; }
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (runner != null && runner.level == level) runner.tick();
        });
    }

    /** Blocks DedicatedServer initialization until this one-time pass is durable and complete. */
    public static void finishBeforePlayers(MinecraftServer server) {
        Runner active = runner;
        if (active == null || active.progress.complete) return;
        ServerLevel level = active.level;
        AtomicBoolean wakeScheduled = new AtomicBoolean();
        server.managedBlock(() -> {
            if (!server.isRunning() || Thread.currentThread().isInterrupted()) {
                active.cancel();
                return true;
            }
            active.tick();
            if (active.failure != null) {
                active.cancel();
                return true;
            }
            boolean roofWork = NetherRoofHoles.pumpStartup(level, active.needsUnloadDrain());
            if (!active.isComplete() && roofWork && wakeScheduled.compareAndSet(false, true)) {
                CompletableFuture.delayedExecutor(10, TimeUnit.MILLISECONDS).execute(() -> {
                    server.execute(() -> wakeScheduled.set(false));
                });
            }
            active.logProgressIfDue();
            return active.isComplete() || active.failure != null;
        });
        if (active.failure != null) {
            server.saveAllChunks(false, true, false);
            throw new IllegalStateException(active.failure);
        }
        if (active.progress.complete) {
            // Both the chunk attachment changes and SavedData completion must survive this startup pass.
            server.saveAllChunks(false, true, false);
        } else {
            active.cancel();
        }
    }

    /** Runs the exact bounded load/apply/attachment driver against selected chunks in a probe world. */
    static boolean finishSelectedForProbe(ServerLevel level, List<ChunkPos> chunks) {
        return finishSelectedForProbeDetailed(level, chunks).complete();
    }

    record ProbeResult(boolean complete, int peakLeasedChunks, int nativeTicketAdds,
                       int reusedTicketPositions, int completedCenters, int flushedBatches, long elapsedMillis) {}

    static ProbeResult finishSelectedForProbeDetailed(ServerLevel level, List<ChunkPos> chunks) {
        Runner selected = new Runner(level, List.copyOf(chunks));
        long start = System.nanoTime();
        boolean complete = driveSelectedForProbe(selected);
        return new ProbeResult(complete, selected.peakLeasedChunks, selected.nativeTicketAdds,
                selected.reusedTicketPositions, selected.completedCenters, selected.flushedBatches,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }

    private static boolean driveSelectedForProbe(Runner selected) {
        MinecraftServer server = selected.level.getServer();
        AtomicBoolean wakeScheduled = new AtomicBoolean();
        // Keep this synchronous probe below the native 60s watchdog interval.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        server.managedBlock(() -> {
            if (!server.isRunning() || Thread.currentThread().isInterrupted() || System.nanoTime() >= deadline) {
                selected.cancel();
                return true;
            }
            selected.tick();
            if (selected.failure != null) { selected.cancel(); return true; }
            boolean roofWork = NetherRoofHoles.pumpStartup(selected.level, selected.needsUnloadDrain());
            if (!selected.isComplete() && roofWork && wakeScheduled.compareAndSet(false, true)) {
                CompletableFuture.delayedExecutor(10, TimeUnit.MILLISECONDS).execute(() ->
                        server.execute(() -> wakeScheduled.set(false)));
            }
            return selected.isComplete() || selected.failure != null;
        });
        selected.cancel();
        return selected.isComplete() && selected.failure == null;
    }

    private static final class Progress extends SavedData {
        int version, region, chunk;
        final List<String> regions;
        boolean complete;
        Progress() { this(VERSION, List.of(), 0, 0, false); }
        Progress(int version, List<String> regions, int region, int chunk, boolean complete) {
            this.version = version; this.regions = new ArrayList<>(regions);
            this.region = region; this.chunk = chunk; this.complete = complete;
        }
        void save() { setDirty(); }
    }

    record Header(int x, int z, int[] locations) {}

    private static final class Runner {
        final ServerLevel level;
        final Progress progress;
        final Path directory;
        final List<ChunkPos> selectedChunks;
        final boolean verifyWindowEvenIfProcessed;
        boolean probeResetDone;
        long windowGeneration;
        long nextCenterRetryNanos;
        CompletableFuture<List<String>> listing;
        CompletableFuture<Header> headerRead;
        CompletableFuture<CompoundTag> chunkRead;
        CompletableFuture<CompoundTag> neighborRead;
        Header header;
        ChunkPos current;
        long retryAt;
        long chunkStartedNanos;
        long nextProgressLogNanos;
        long selectedIndex;
        int cursorRegion, cursorChunk;
        int peakLeasedChunks, nativeTicketAdds, reusedTicketPositions, completedCenters, flushedBatches;
        int neighborIndex;
        String stage = "region-list";
        final List<ChunkPos> companionTickets = new ArrayList<>(8);
        final List<ChunkPos> ticketedChunks = new ArrayList<>(9);
        final List<CompletableFuture<?>> chunkLoads = new ArrayList<>(9);
        final java.util.Set<Long> loadedBeforeTicket = new java.util.HashSet<>();
        final java.util.Map<Long, ChunkPos> batchTickets = new java.util.LinkedHashMap<>();
        final List<ChunkPos> awaitingUnload = new ArrayList<>(9);
        long unloadStartedNanos;
        boolean ticketed;
        boolean standalone;
        boolean cancelled;
        boolean drainingBatch;
        String failure;

        Runner(ServerLevel level) {
            this.level = level;
            this.progress = level.getDataStorage().computeIfAbsent(TYPE);
            if (progress.version != VERSION) {
                progress.version = VERSION; progress.regions.clear(); progress.region = progress.chunk = 0;
                progress.complete = false; progress.save();
            }
            cursorRegion = progress.region; cursorChunk = progress.chunk;
            directory = DimensionType.getStorageFolder(level.dimension(),
                    level.getServer().getWorldPath(LevelResource.ROOT)).resolve("region");
            selectedChunks = null;
            verifyWindowEvenIfProcessed = false;
        }

        Runner(ServerLevel level, List<ChunkPos> selectedChunks) {
            this.level = level;
            this.progress = new Progress(VERSION, List.of(), 0, 0, false);
            this.directory = null;
            this.selectedChunks = selectedChunks;
            this.verifyWindowEvenIfProcessed = true;
            this.standalone = true;
        }

        void tick() {
            if (cancelled) return;
            if (drainingBatch) { waitForReleasedChunks(); return; }
            if (progress.complete || System.nanoTime() < retryAt) return;
            if (current != null) { serviceCurrentChunk(); return; }
            // Reserve a whole 3x3 window before admitting another center. Shared
            // neighbors retain their one native lease and need no disk reload.
            if (batchTickets.size() > MAX_BATCH_CHUNKS - WINDOW_CHUNKS) { drainBatch(); return; }
            if (selectedChunks != null) {
                if (selectedIndex >= selectedChunks.size()) {
                    if (!batchTickets.isEmpty()) { drainBatch(); return; }
                    progress.complete = true; return;
                }
                startChunk(selectedChunks.get((int) selectedIndex));
                return;
            }
            if (header == null) {
                if (progress.regions.isEmpty()) { listRegions(); return; }
                if (cursorRegion >= progress.regions.size()) {
                    progress.complete = true; progress.save();
                    LOGGER.info("Nether roof startup prewarm complete");
                    return;
                }
                if (headerRead == null) readHeader();
                return;
            }
            while (cursorChunk < REGION_CHUNKS && header.locations[cursorChunk] == 0) cursorChunk++;
            if (cursorChunk >= REGION_CHUNKS) {
                if (!batchTickets.isEmpty()) { drainBatch(); return; }
                cursorRegion++; cursorChunk = 0; header = null; commitCursor(); return;
            }
            int index = cursorChunk;
            ChunkPos pos = new ChunkPos(header.x * 32 + index % 32, header.z * 32 + index / 32);
            startChunk(pos);
        }

        private void startChunk(ChunkPos pos) {
            current = pos; chunkStartedNanos = System.nanoTime(); neighborIndex = 0; stage = "starting"; probeResetDone = false;
            nextCenterRetryNanos = 0;
            serviceCurrentChunk();
        }

        private void serviceCurrentChunk() {
            if (System.nanoTime() - chunkStartedNanos >= CHUNK_DEADLINE_NANOS) {
                failure = "Nether roof startup prewarm timed out at " + current
                        + " after 60 seconds at stage " + stage + "; loaded="
                        + (level.getChunkSource().getChunkNow(current.x(), current.z()) != null)
                        + "; loadFutures=" + chunkLoads.stream().map(future -> future.isCompletedExceptionally()
                                ? "failed" : future.isDone() ? "done" : "pending").toList()
                        + "; neighbor=" + neighborIndex + "/8"
                        + "; progress remains incomplete";
                progress.save(); releaseTickets();
                LOGGER.error(failure);
                return;
            }
            var alreadyLoaded = level.getChunkSource().getChunkNow(current.x(), current.z());
            if (alreadyLoaded != null && NetherRoofHoles.roofTerrainProcessed(alreadyLoaded)
                    && !verifyWindowEvenIfProcessed) {
                advance(); return;
            }
            if (!ticketed) {
                if (alreadyLoaded != null) {
                    stage = "center-ticket-load";
                    ticket(current); ticketed = true;
                } else {
                    if (chunkRead != null) return;
                    stage = "center-status-read";
                    readChunkStatus(current, false);
                    return;
                }
            }
            if (neighborRead != null) return;
            while (neighborIndex < 8) {
                ChunkPos neighbor = neighborPosition(current, neighborIndex);
                if (level.getChunkSource().getChunkNow(neighbor.x(), neighbor.z()) != null) {
                    stage = "neighbor-ticket-load-" + neighborIndex;
                    ticket(neighbor); companionTickets.add(neighbor); neighborIndex++;
                    return;
                }
                stage = "neighbor-status-read-" + neighborIndex;
                readChunkStatus(neighbor, true);
                return;
            }
            for (ChunkPos companion : companionTickets)
                if (level.getChunkSource().getChunkNow(companion.x(), companion.z()) == null) return;
            var loaded = level.getChunkSource().getChunkNow(current.x(), current.z());
            if (loaded == null) return;
            if (NetherRoofHoles.roofTerrainProcessed(loaded)) {
                if (!verifyWindowEvenIfProcessed || probeResetDone) { advance(); return; }
                NetherRoofHoles.clearProcessedForStartupProbe(loaded);
                probeResetDone = true;
            }
            stage = NetherRoofHoles.startupRoofStage(level, current);
            long now = System.nanoTime();
            if (now >= nextCenterRetryNanos) {
                nextCenterRetryNanos = now + TimeUnit.MILLISECONDS.toNanos(250);
                NetherRoofHoles.retryStartupChunk(level, loaded);
            }
            NetherRoofHoles.prewarmExistingChunk(level, loaded);
            if (NetherRoofHoles.roofTerrainProcessed(loaded)) advance();
        }

        private void readChunkStatus(ChunkPos pos, boolean neighbor) {
            long generation = windowGeneration;
            // Read native chunk NBT first. Only FULL records are eligible; a ticket is
            // never allowed to turn a missing or partial slot into newly generated terrain.
            CompletableFuture<CompoundTag> read = level.getChunkSource().chunkMap.read(pos).thenApply(optional ->
                    optional != null && optional.isPresent() ? optional.get() : null);
            if (neighbor) neighborRead = read;
            else chunkRead = read;
            read.whenCompleteAsync((tag, readFailure) -> {
                if (!active() || generation != windowGeneration) return;
                if (neighbor) neighborRead = null; else chunkRead = null;
                if (readFailure != null) { stage = "native-status-read-retry"; retry(); return; }
                if (!isFullChunkTag(tag)) {
                    if (neighbor) neighborIndex++;
                    else advance();
                    return;
                }
                if (!neighbor && isRoofProcessedChunkTag(tag) && !verifyWindowEvenIfProcessed) {
                    stage = "persisted-proc-v4";
                    advance();
                    return;
                }
                ticket(pos);
                if (neighbor) { companionTickets.add(pos); neighborIndex++; }
                else ticketed = true;
            }, level.getServer());
        }

        private void ticket(ChunkPos pos) {
            for (ChunkPos existing : ticketedChunks) if (existing.equals(pos)) return;
            ticketedChunks.add(pos);
            if (batchTickets.containsKey(pos.pack())) { reusedTicketPositions++; return; }
            if (batchTickets.size() >= MAX_BATCH_CHUNKS) throw new IllegalStateException("Roof prewarm lease bound exceeded");
            if (level.getChunkSource().getChunkNow(pos.x(), pos.z()) != null) loadedBeforeTicket.add(pos.pack());
            batchTickets.put(pos.pack(), pos);
            nativeTicketAdds++;
            peakLeasedChunks = Math.max(peakLeasedChunks, batchTickets.size());
            stage = "native-full-load:" + pos;
            CompletableFuture<?> load = level.getChunkSource().addTicketAndLoadWithRadius(TICKET, pos, 0);
            chunkLoads.add(load);
            long generation = windowGeneration;
            load.whenCompleteAsync((result, loadFailure) -> {
                if (!active() || generation != windowGeneration || !chunkLoads.contains(load)) return;
                if (loadFailure == null && (!(result instanceof ChunkResult<?> chunkResult)
                        || chunkResult.isSuccess())) return;
                failure = "Native FULL load failed for validated chunk " + pos
                        + (loadFailure == null ? ": unsuccessful chunk result" : ": " + loadFailure);
                LOGGER.error(failure);
            }, level.getServer());
        }

        private static ChunkPos neighborPosition(ChunkPos center, int index) {
            // Clockwise around the center, excluding (0,0).
            return switch (index) {
                case 0 -> new ChunkPos(center.x() - 1, center.z() - 1);
                case 1 -> new ChunkPos(center.x(), center.z() - 1);
                case 2 -> new ChunkPos(center.x() + 1, center.z() - 1);
                case 3 -> new ChunkPos(center.x() - 1, center.z());
                case 4 -> new ChunkPos(center.x() + 1, center.z());
                case 5 -> new ChunkPos(center.x() - 1, center.z() + 1);
                case 6 -> new ChunkPos(center.x(), center.z() + 1);
                default -> new ChunkPos(center.x() + 1, center.z() + 1);
            };
        }

        void listRegions() {
            if (listing != null) return;
            listing = CompletableFuture.supplyAsync(() -> {
                try (var paths = Files.list(directory)) {
                    return paths.filter(path -> REGION.matcher(path.getFileName().toString()).matches())
                            .map(path -> path.getFileName().toString()).sorted().toList();
                } catch (java.nio.file.NoSuchFileException missing) { return List.<String>of(); }
                catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
            });
            listing.whenCompleteAsync((names, failure) -> {
                listing = null;
                if (!active()) return;
                if (failure != null) { stage = "region-list-retry"; retry(); return; }
                progress.regions.addAll(names); progress.save();
                if (names.isEmpty()) { progress.complete = true; progress.save(); }
            }, level.getServer());
        }

        void readHeader() {
            String name = progress.regions.get(cursorRegion);
            headerRead = CompletableFuture.supplyAsync(() -> {
                ByteBuffer bytes = ByteBuffer.allocate(HEADER_BYTES);
                try (FileChannel channel = FileChannel.open(directory.resolve(name), StandardOpenOption.READ)) {
                    while (bytes.hasRemaining() && channel.read(bytes) >= 0) { }
                } catch (java.nio.file.NoSuchFileException missing) { }
                catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
                return decodeRegionHeader(name, bytes.array());
            });
            headerRead.whenCompleteAsync((value, failure) -> {
                headerRead = null; if (!active()) return;
                if (failure != null) { stage = "region-header-retry"; retry(); return; } header = value;
            }, level.getServer());
        }

        void advance() {
            releaseWindow();
            current = null;
            completedCenters++;
            if (selectedChunks == null) cursorChunk++;
            else selectedIndex++;
            if (batchTickets.isEmpty()) commitCursor();
        }
        boolean needsUnloadDrain() { return !awaitingUnload.isEmpty(); }
        boolean isComplete() { return progress.complete && !drainingBatch && batchTickets.isEmpty(); }
        private void drainBatch() {
            for (ChunkPos pos : batchTickets.values())
                if (!loadedBeforeTicket.contains(pos.pack())) awaitingUnload.add(pos);
            releaseTickets();
            drainingBatch = true;
            unloadStartedNanos = System.nanoTime();
            if (awaitingUnload.isEmpty()) finishBatch();
        }
        private void finishBatch() {
            stage = "batch-save-flush";
            try {
                // Unload removal alone only queues writes. The native region IO
                // barrier also saves modified chunks that were loaded beforehand.
                level.getChunkSource().save(true);
            } catch (RuntimeException saveFailure) {
                failure = "Nether roof startup prewarm batch save failed; cursor remains at last checkpoint";
                LOGGER.error(failure, saveFailure);
                return;
            }
            flushedBatches++;
            commitCursor();
            drainingBatch = false;
        }
        private void commitCursor() {
            progress.region = cursorRegion; progress.chunk = cursorChunk; progress.save();
        }
        private void waitForReleasedChunks() {
            var pendingUnloads = ((ChunkMapStartupUnloadAccess) level.getChunkSource().chunkMap).gv2$pendingUnloads();
            stage = "batch-unload-wait:" + awaitingUnload.size();
            awaitingUnload.removeIf(pos -> level.getChunkSource().getChunkNow(pos.x(), pos.z()) == null
                    && !pendingUnloads.containsKey(pos.pack()));
            if (awaitingUnload.isEmpty()) { finishBatch(); return; }
            if (System.nanoTime() - unloadStartedNanos >= CHUNK_DEADLINE_NANOS) {
                failure = "Nether roof startup prewarm could not unload its bounded chunk window after 60 seconds: "
                        + awaitingUnload;
                progress.save();
                LOGGER.error(failure);
            }
        }
        void retry() {
            retryAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            CompletableFuture.delayedExecutor(5, TimeUnit.SECONDS).execute(() ->
                    level.getServer().execute(() -> { /* wake managedBlock for the persisted-cursor retry */ }));
        }
        boolean active() { return !cancelled && (standalone || runner == this); }
        void cancel() { cancelled = true; releaseTickets(); }
        void logProgressIfDue() {
            long now = System.nanoTime();
            if (now < nextProgressLogNanos) return;
            nextProgressLogNanos = now + TimeUnit.SECONDS.toNanos(5);
            LOGGER.info("Nether roof startup prewarm: region {}/{}, slot {}, chunk {}, stage {}",
                    Math.min(cursorRegion + 1, progress.regions.size()), progress.regions.size(), cursorChunk,
                    current, stage);
        }
        void releaseTickets() {
            releaseWindow();
            for (ChunkPos pos : batchTickets.values())
                level.getChunkSource().removeTicketWithRadius(TICKET, pos, 0);
            batchTickets.clear(); loadedBeforeTicket.clear();
        }
        private void releaseWindow() {
            // A released window may complete outstanding status/load futures later.
            // Their callbacks must never mutate the next window or report its
            // intentional unload as a startup failure.
            windowGeneration++;
            ticketedChunks.clear();
            chunkLoads.clear();
            ticketed = false;
            companionTickets.clear(); chunkRead = null; neighborRead = null; neighborIndex = 0;
        }
    }

    static boolean isFullChunkTag(CompoundTag tag) {
        return tag != null && "minecraft:full".equals(tag.getStringOr("Status", ""));
    }

    static boolean isRoofProcessedChunkTag(CompoundTag tag) {
        return tag != null && tag.getCompoundOrEmpty("fabric:attachments")
                .getBooleanOr("govnoshevanie2:nether_roof_terrain_v4", false);
    }

    static Header decodeRegionHeader(String name, byte[] rawHeader) {
        Matcher m = REGION.matcher(name);
        if (!m.matches()) throw new IllegalArgumentException("Invalid region filename: " + name);
        int rx = Integer.parseInt(m.group(1)), rz = Integer.parseInt(m.group(2));
        int[] locations = new int[REGION_CHUNKS];
        ByteBuffer bytes = ByteBuffer.wrap(rawHeader, 0, Math.min(HEADER_BYTES, rawHeader.length));
        for (int i = 0; i < locations.length && bytes.remaining() >= 4; i++) locations[i] = bytes.getInt();
        return new Header(rx, rz, locations);
    }

    static boolean probeProgressCodecRoundTrip() {
        Progress defaults = CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, new CompoundTag()).result().orElse(null);
        Progress sample = new Progress(VERSION, List.of("r.-1.2.mca"), 0, 17, false);
        var encoded = CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, sample).result().orElse(null);
        Progress restored = encoded == null ? null : CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, encoded)
                .result().orElse(null);
        return defaults != null && defaults.regions.isEmpty() && !defaults.complete
                && restored != null && restored.version == VERSION && restored.regions.equals(sample.regions)
                && restored.region == sample.region && restored.chunk == sample.chunk && !restored.complete;
    }
}
