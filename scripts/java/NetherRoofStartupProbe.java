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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/** Console-only, one loaded existing-chunk check for the Nether roof startup prewarm path. */
public final class NetherRoofStartupProbe implements ModInitializer {
    private static final Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private MinecraftServer server;
    private ServerLevel nether;
    private LevelChunk chunk;
    private boolean done;
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();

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
        require(selected.size() == 2, "two separated stored FULL Nether chunks exist for the bounded fixture");
        require(NetherRoofStartupPrewarm.finishSelectedForProbe(nether, selected),
                "selected-chunk startup driver completed across both release windows");
        for (ChunkPos pos : selected) {
            chunk = nether.getChunkSource().getChunkNow(pos.x(), pos.z());
            require(chunk == null || NetherRoofHoles.roofTerrainProcessed(chunk),
                    "selected existing chunk reached PROCESSED_V4 at " + pos);
        }
        finish(null);
    }

    private List<ChunkPos> firstStoredFullChunks(ServerLevel level) throws IOException {
        Path regions = net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),
                server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)).resolve("region");
        List<String> names;
        try (var paths = Files.list(regions)) {
            names = paths.filter(path -> REGION.matcher(path.getFileName().toString()).matches())
                    .map(path -> path.getFileName().toString())
                    .sorted(java.util.Comparator.comparingInt((String name) -> name.equals("r.0.0.mca") ? 0 : 1)
                            .thenComparing(java.util.Comparator.naturalOrder())).limit(64).toList();
        }
        int examined = 0;
        List<ChunkPos> selected = new ArrayList<>(2);
        for (String name : names) {
            byte[] raw;
            try (var input = Files.newInputStream(regions.resolve(name))) { raw = input.readNBytes(4096); }
            var header = NetherRoofStartupPrewarm.decodeRegionHeader(name, raw);
            for (int i = 0; i < header.locations().length && examined < 64; i++) {
                if (header.locations()[i] == 0) continue;
                examined++;
                ChunkPos pos = new ChunkPos(header.x() * 32 + i % 32, header.z() * 32 + i / 32);
                CompletableFuture<Boolean> read = level.getChunkSource().chunkMap.read(pos).thenApply(optional ->
                        optional != null && optional.isPresent()
                                && NetherRoofStartupPrewarm.isFullChunkTag(optional.get()));
                server.managedBlock(read::isDone);
                if (!read.join()) continue;
                if (selected.isEmpty()) selected.add(pos);
                else if (Math.max(Math.abs(selected.getFirst().x() - pos.x()),
                        Math.abs(selected.getFirst().z() - pos.z())) >= 3) {
                    selected.add(pos);
                    return selected;
                }
            }
            if (examined >= 64) break;
        }
        return selected;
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
                    Map.of("status", status, "checks", checks, "failures", failures)));
        } catch (Throwable reportFailure) {
            System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.ERROR,
                    "Could not write Nether roof startup probe report", reportFailure);
        }
    }
}
