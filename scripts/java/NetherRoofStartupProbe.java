package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/** Console-only, one loaded existing-chunk check for the Nether roof startup prewarm path. */
public final class NetherRoofStartupProbe implements ModInitializer {
    private static final Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final int BATCH_PROBE_CENTERS = 12;
    private MinecraftServer server;
    private ServerLevel nether;
    private LevelChunk chunk;
    private boolean done;
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private Map<String, Object> batchStats = Map.of();

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            this.server = server;
            try { setup(); } catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("probe stopped before roof processing completed"));
        });
    }

    private void setup() throws IOException {
        require(NetherRoofStartupPrewarm.probeProgressCodecRoundTrip(), "progress codec defaults and round-trip");
        byte[] rawHeader = new byte[4096];
        java.nio.ByteBuffer.wrap(rawHeader).putInt(0x020003).putInt(0x060007);
        var parsedHeader = NetherRoofStartupPrewarm.decodeRegionHeader("r.-3.12.mca", rawHeader);
        require(parsedHeader.x() == -3 && parsedHeader.z() == 12
                && parsedHeader.locations()[0] == 0x020003 && parsedHeader.locations()[1] == 0x060007,
                "region filename coordinates and occupied header slots decode exactly");
        boolean malformedRejected = false;
        try { NetherRoofStartupPrewarm.decodeRegionHeader("r.x.12.mca", rawHeader); }
        catch (IllegalArgumentException expected) { malformedRejected = true; }
        require(malformedRejected, "malformed region filenames are rejected");
        CompoundTag full = new CompoundTag(); full.putString("Status", "minecraft:full");
        CompoundTag partial = new CompoundTag(); partial.putString("Status", "minecraft:features");
        CompoundTag wrongCase = new CompoundTag(); wrongCase.putString("Status", "Minecraft:full");
        require(NetherRoofStartupPrewarm.isFullChunkTag(full), "native FULL status accepted");
        require(!NetherRoofStartupPrewarm.isFullChunkTag(partial)
                && !NetherRoofStartupPrewarm.isFullChunkTag(wrongCase)
                && !NetherRoofStartupPrewarm.isFullChunkTag(new CompoundTag())
                && !NetherRoofStartupPrewarm.isFullChunkTag(null), "partial and missing status rejected");
        CompoundTag processedTag = new CompoundTag();
        CompoundTag attachments = new CompoundTag();
        attachments.putBoolean("govnoshevanie2:nether_roof_terrain_v4", true);
        processedTag.put("fabric:attachments", attachments);
        require(NetherRoofStartupPrewarm.isRoofProcessedChunkTag(processedTag)
                && !NetherRoofStartupPrewarm.isRoofProcessedChunkTag(new CompoundTag()),
                "persistent PROCESSED_V4 attachment is read from native chunk NBT");

        nether = server.getLevel(Level.NETHER);
        require(nether != null, "Nether level exists");
        List<ChunkPos> selected = firstStoredFullChunks(nether);
        require(selected.size() == BATCH_PROBE_CENTERS,
                "twelve stored FULL Nether centers exist, including an adjacent pair and distant centers");
        Set<Long> initiallyLoaded = new HashSet<>();
        Set<Long> windowCandidates = new HashSet<>();
        Set<Long> unavailableNeighbors = new HashSet<>();
        ChunkPos absentProbe = new ChunkPos(100000, 100000);
        require(nether.getChunkSource().getChunkNow(absentProbe.x(), absentProbe.z()) == null
                        && !NetherRoofStartupPrewarm.isFullChunkTag(readStoredChunk(absentProbe)),
                "far missing chunk fixture is absent before selected processing");
        for (int centerIndex = 0; centerIndex < selected.size(); centerIndex++) {
            ChunkPos center = selected.get(centerIndex);
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                ChunkPos pos = new ChunkPos(center.x() + dx, center.z() + dz);
                windowCandidates.add(pos.pack());
                if (nether.getChunkSource().getChunkNow(pos.x(), pos.z()) != null) {
                    initiallyLoaded.add(pos.pack());
                } else if (dx != 0 || dz != 0) {
                    CompoundTag tag = readStoredChunk(pos);
                    if (centerIndex >= 2 && !NetherRoofStartupPrewarm.isFullChunkTag(tag)) {
                        unavailableNeighbors.add(pos.pack());
                    }
                }
            }
        }
        NetherRoofStartupPrewarm.ProbeResult result =
                NetherRoofStartupPrewarm.finishSelectedForProbeDetailed(nether, selected);
        batchStats = Map.of("selectedCenters", selected.size(), "peakLeasedChunks", result.peakLeasedChunks(),
                "nativeTicketAdds", result.nativeTicketAdds(), "reusedTicketPositions", result.reusedTicketPositions(),
                "completedCenters", result.completedCenters(), "flushedBatches", result.flushedBatches(),
                "elapsedMillis", result.elapsedMillis());
        require(result.complete(), "selected-chunk startup driver completed");
        require(result.peakLeasedChunks() <= 32,
                "retained exact-radius-0 tickets peaked at or below 32 (" + result.peakLeasedChunks() + ")");
        require(result.reusedTicketPositions() > 0,
                "adjacent centers reused their shared ticket positions");
        require(result.nativeTicketAdds() > 32,
                "selected windows exceeded 32 unique native ticket positions (" + result.nativeTicketAdds() + ")");
        require(result.flushedBatches() >= 2,
                "selected centers crossed at least two durable batch checkpoints (" + result.flushedBatches() + ")");
        require(result.completedCenters() == selected.size(),
                "every selected center completed before checkpointing (" + result.completedCenters() + ")");
        for (long packed : windowCandidates) {
            ChunkPos pos = new ChunkPos(ChunkPos.getX(packed), ChunkPos.getZ(packed));
            if (!initiallyLoaded.contains(packed)) {
                require(nether.getChunkSource().getChunkNow(pos.x(), pos.z()) == null,
                        "newly ticket-loaded window chunk unloaded after its batch at " + pos);
            }
        }
        for (ChunkPos pos : selected) {
            chunk = nether.getChunkSource().getChunkNow(pos.x(), pos.z());
            require(chunk == null || NetherRoofHoles.roofTerrainProcessed(chunk),
                    "selected existing chunk reached PROCESSED_V4 at " + pos);
            CompoundTag saved = readStoredChunk(pos);
            require(NetherRoofStartupPrewarm.isRoofProcessedChunkTag(saved),
                    "PROCESSED_V4 attachment survived native save/reload at " + pos);
        }
        for (long packed : unavailableNeighbors) {
            ChunkPos pos = new ChunkPos(ChunkPos.getX(packed), ChunkPos.getZ(packed));
            require(nether.getChunkSource().getChunkNow(pos.x(), pos.z()) == null,
                    "missing or partial neighbor was not promoted to a loaded chunk at " + pos);
            require(!NetherRoofStartupPrewarm.isFullChunkTag(readStoredChunk(pos)),
                    "missing or partial neighbor was not generated at " + pos);
        }
        require(nether.getChunkSource().getChunkNow(absentProbe.x(), absentProbe.z()) == null
                        && !NetherRoofStartupPrewarm.isFullChunkTag(readStoredChunk(absentProbe)),
                "far missing chunk fixture remained absent and ungenerated");
        finish(null);
    }

    private CompoundTag readStoredChunk(ChunkPos pos) {
        CompletableFuture<CompoundTag> read = nether.getChunkSource().chunkMap.read(pos).thenApply(optional ->
                optional != null && optional.isPresent() ? optional.get() : null);
        server.managedBlock(read::isDone);
        return read.join();
    }

    private List<ChunkPos> firstStoredFullChunks(ServerLevel level) throws IOException {
        Path regions = net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),
                server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)).resolve("region");
        List<String> names;
        try (var paths = Files.list(regions)) {
            names = paths.filter(path -> REGION.matcher(path.getFileName().toString()).matches())
                    .map(path -> path.getFileName().toString())
                    .sorted(java.util.Comparator.comparingInt((String name) -> name.equals("r.-1.-1.mca") ? 0
                                    : name.equals("r.0.0.mca") ? 1 : 2)
                            .thenComparing(java.util.Comparator.naturalOrder())).limit(4).toList();
        }
        int examined = 0;
        List<ChunkPos> fullCandidates = new ArrayList<>(1024);
        for (String name : names) {
            if (examined >= 1024 || fullCandidates.size() >= 1024) break;
            byte[] raw;
            try (var input = Files.newInputStream(regions.resolve(name))) { raw = input.readNBytes(4096); }
            var header = NetherRoofStartupPrewarm.decodeRegionHeader(name, raw);
            for (int i = 0; i < header.locations().length && examined < 1024; i++) {
                if (header.locations()[i] == 0) continue;
                examined++;
                ChunkPos pos = new ChunkPos(header.x() * 32 + i % 32, header.z() * 32 + i / 32);
                CompletableFuture<Boolean> read = level.getChunkSource().chunkMap.read(pos).thenApply(optional ->
                        optional != null && optional.isPresent()
                                && NetherRoofStartupPrewarm.isFullChunkTag(optional.get()));
                server.managedBlock(read::isDone);
                if (read.join()) fullCandidates.add(pos);
            }
        }
        return selectBatchCenters(fullCandidates);
    }

    private static List<ChunkPos> selectBatchCenters(List<ChunkPos> candidates) {
        for (int first = 0; first < candidates.size(); first++) {
            ChunkPos a = candidates.get(first);
            for (int second = first + 1; second < candidates.size(); second++) {
                ChunkPos b = candidates.get(second);
                if (!adjacent(a, b)) continue;
                List<ChunkPos> selected = new ArrayList<>(BATCH_PROBE_CENTERS);
                selected.add(a);
                selected.add(b);
                for (ChunkPos candidate : candidates) {
                    if (selected.size() == BATCH_PROBE_CENTERS) break;
                    if (separatedFromAll(selected, candidate, 3)) selected.add(candidate);
                }
                if (selected.size() == BATCH_PROBE_CENTERS) return selected;
            }
        }
        return List.of();
    }

    private static boolean separatedFromAll(List<ChunkPos> positions, ChunkPos candidate, int distance) {
        for (ChunkPos existing : positions) if (chebyshevDistance(existing, candidate) < distance) return false;
        return true;
    }

    private static boolean adjacent(ChunkPos first, ChunkPos second) {
        return chebyshevDistance(first, second) == 1;
    }

    private static int chebyshevDistance(ChunkPos first, ChunkPos second) {
        return Math.max(Math.abs(first.x() - second.x()), Math.abs(first.z() - second.z()));
    }

    private void require(boolean condition, String check) {
        if (condition) {
            checks.add(check);
            System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.INFO, "Nether roof startup probe PASS: " + check);
        } else {
            failures.add(check);
            throw new AssertionError(check);
        }
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        if (failure == null) {
            System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.INFO,
                    "Nether roof startup probe PASS: selected existing chunk reached PROCESSED_V4");
        } else {
            failures.add(failure.toString());
            System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.ERROR,
                    "Nether roof startup probe FAILED", failure);
        }
        try {
            String reportPath = System.getProperty("gv2.edgeReport");
            if (reportPath == null) throw new IllegalStateException("gv2.edgeReport property is required");
            String status = failure == null && failures.isEmpty() ? "PASS" : "FAIL";
            Files.writeString(Path.of(reportPath), new Gson().toJson(
                    Map.of("status", status, "checks", checks, "failures", failures,
                            "batchStats", batchStats)));
        } catch (Throwable reportFailure) {
            System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.ERROR,
                    "Could not write Nether roof startup probe report", reportFailure);
        }
    }
}
