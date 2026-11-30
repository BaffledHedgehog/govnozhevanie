package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.structures.EndCityPieces;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Console-only native structure/frame migration check. */
public final class EndShipRewardProbe implements ModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.shipWork", "../.tools/end-ship-reward-probe"));
    private final boolean restart = Boolean.getBoolean("gv2.shipRestart");
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private final Map<ChunkPos, Boolean> forced = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel level;
    private Structure city;
    private BlockPos marker, neighbor, markerSupport, neighborSupport;
    private ChunkPos startPos, markerPos;
    private ItemFrame markerFrame, neighborFrame;
    private TemplateStructurePiece fixturePiece;
    private LevelChunk startChunk, markerChunk;
    private Map<Structure, StructureStart> oldStartStarts, oldMarkerStarts;
    private Map<Structure, LongSet> oldStartRefs, oldMarkerRefs;
    private net.minecraft.world.level.block.state.BlockState markerBlock, neighborBlock;
    private boolean done, fixtureInstalled;
    private int ticks, loadedTicks;
    private boolean replacementCreated;
    private int replacementAtTick;

    @Override public void onInitialize() {
        if (!Boolean.getBoolean("gv2.endShipRewardProbe")) return;
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            level = s.getLevel(Level.END);
            if (level == null) { failures.add("End level unavailable"); finish(); return; }
            city = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                    .getOrThrow(BuiltinStructures.END_CITY).value();
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (s == server && !done) { failures.add("server stopped before probe finished"); restoreFixture(); releaseChunks(); }
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server || level == null) return;
        try {
            if (++ticks == 1) {
                Files.createDirectories(work);
                if (restart) beginRestart(); else beginFirst();
            }
            if (done) return;
            ChunkPos a = startPos, b = markerPos;
            if (a == null || b == null) throw new IllegalStateException("fixture chunks not initialized");
            if (level.isPositionTickingWithEntitiesLoaded(a.pack()) && level.isPositionTickingWithEntitiesLoaded(b.pack())) loadedTicks++;
            else loadedTicks = 0;
            if (ticks > 120 || loadedTicks > 100) throw new IllegalStateException("fixture chunks failed entity-ticking warmup");
            if (ticks < 40 || loadedTicks < 5) return;
            if (restart) checkRestart(); else checkFirst();
        } catch (Throwable error) {
            failures.add(error.getClass().getSimpleName() + ": " + error.getMessage());
            error.printStackTrace();
            finish();
        }
    }

    private void beginFirst() throws Exception {
        Fixture f = findFixture();
        marker = f.marker; neighbor = marker.south(); startPos = f.start; markerPos = f.markerChunk; fixturePiece = f.piece;
        require(!startPos.equals(markerPos), "ship marker is in a separate referenced chunk");
        force(startPos); force(markerPos);
        startChunk = chunk(startPos); markerChunk = chunk(markerPos);
        require(!hasValidStart(startChunk) && !hasValidStart(markerChunk),
                "fixture start chunks have no existing End City starts");
        require(markerChunk.getReferencesForStructure(city).isEmpty(), "marker chunk has no preexisting End City references");
        snapshotChunks();
        markerSupport = marker.relative(facing().getOpposite()); neighborSupport = neighbor.relative(facing().getOpposite());
        require(level.getBlockState(marker).isAir() && level.getBlockState(neighbor).isAir(), "fixture frame positions are clear");
        require(level.getBlockState(markerSupport).isAir() && level.getBlockState(neighborSupport).isAir(), "fixture support positions are clear");
        markerBlock = level.getBlockState(markerSupport); neighborBlock = level.getBlockState(neighborSupport);
        level.setBlock(markerSupport, Blocks.END_STONE_BRICKS.defaultBlockState(), 3);
        level.setBlock(neighborSupport, Blocks.END_STONE_BRICKS.defaultBlockState(), 3);
        markerFrame = addFrame(marker);
        neighborFrame = addFrame(neighbor);
        fixtureInstalled = true;
        checks.add("native ship template marker installed with a separate End City start reference");
    }

    private Fixture findFixture() {
        Rotation rotation = Rotation.CLOCKWISE_90;
        // The scratch End may already have generated structures at any particular coordinate.
        // Try a small deterministic set of widely separated start chunks and accept only pristine,
        // currently loadable chunks. Rejected candidates are immediately unforced again.
        for (int candidate = 0; candidate < 64; candidate++) {
            int cx = 300000 + candidate * 977;
            int cz = 300001 + candidate * 613;
            BlockPos origin = new BlockPos((cx << 4) + (candidate & 15), 100, (cz << 4) + ((candidate * 7) & 15));
            var piece = new EndCityPieces.EndCityPiece(level.getStructureTemplateManager(), "ship", origin, rotation, true);
            Direction facing = rotation.rotate(Direction.SOUTH);
            for (StructureTemplate.StructureBlockInfo info : piece.template().filterBlocks(
                    piece.templatePosition(), piece.placeSettings(), Blocks.STRUCTURE_BLOCK)) {
                if (info.nbt() == null || !"Elytra".equals(info.nbt().getStringOr("metadata", ""))) continue;
                BlockPos pos = info.pos().immutable();
                ChunkPos markerChunk = chunkPos(pos);
                ChunkPos start = chunkPos(origin);
                if (!markerChunk.equals(start) && markerChunk.equals(chunkPos(pos.south())
                        ) && markerChunk.equals(chunkPos(pos.relative(facing.getOpposite())))
                        && markerChunk.equals(chunkPos(pos.south().relative(facing.getOpposite())))) {
                    force(start); force(markerChunk);
                    LevelChunk startData = chunk(start), markerData = chunk(markerChunk);
                    boolean pristine = !hasValidStart(startData)
                            && !hasValidStart(markerData)
                            && startData.getReferencesForStructure(city).isEmpty()
                            && markerData.getReferencesForStructure(city).isEmpty()
                            && level.getBlockState(pos).isAir() && level.getBlockState(pos.south()).isAir()
                            && level.getBlockState(pos.relative(facing.getOpposite())).isAir()
                            && level.getBlockState(pos.south().relative(facing.getOpposite())).isAir();
                    if (pristine) return new Fixture(pos, markerChunk, start, piece);
                    unforce(start); unforce(markerChunk);
                }
            }
        }
        throw new IllegalStateException("no pristine candidate for native ship marker in bounded search");
    }

    private void checkFirst() throws Exception {
        if (markerFrame == null || markerFrame.isRemoved()) markerFrame = findFrame(marker);
        if (neighborFrame == null || neighborFrame.isRemoved()) neighborFrame = findFrame(neighbor);
        if (!replacementCreated) {
            require(markerFrame != null && markerFrame.getItem().is(Content.DRAGON_CHESTPLATE), "exact native marker frame received dragon chestplate");
            require(neighborFrame != null && neighborFrame.getItem().isEmpty(), "adjacent non-marker frame stayed empty");
            checks.add("exact transformed marker matched and adjacent frame was ignored");
            markerFrame.setItem(ItemStack.EMPTY, false);
            UUID oldId = markerFrame.getUUID();
            markerFrame.discard();
            markerFrame = addFrame(marker);
            require(!markerFrame.getUUID().equals(oldId), "replacement marker frame has a new UUID");
            replacementCreated = true; replacementAtTick = ticks;
            return;
        }
        if (ticks - replacementAtTick < 40) return;
        require(markerFrame.getItem().isEmpty(), "claimed marker did not refill a replacement empty frame");
        checks.add("claimed marker did not refill after reward collection and frame replacement");
        Files.writeString(work.resolve("fixture.properties"), marker.asLong() + "\n" + startPos.pack() + "\n" + markerPos.pack() + "\n");
        Files.writeString(work.resolve("phase1.json"), json("PASS", checks, failures));
        markerFrame.discard(); markerFrame = null; neighborFrame.discard(); neighborFrame = null;
        fixtureInstalled = false; // Persist structure/support for the second process; its finally performs final cleanup.
        finish();
    }

    private void beginRestart() throws Exception {
        String[] data = Files.readString(work.resolve("fixture.properties")).trim().split("\\R");
        require(data.length == 3, "phase-one fixture metadata exists");
        marker = BlockPos.of(Long.parseLong(data[0])); neighbor = marker.south();
        startPos = ChunkPos.unpack(Long.parseLong(data[1])); markerPos = ChunkPos.unpack(Long.parseLong(data[2]));
        require(!startPos.equals(markerPos), "persisted fixture uses separate start and marker chunks");
        force(startPos); force(markerPos);
        startChunk = chunk(startPos); markerChunk = chunk(markerPos);
        require(startChunk.getStartForStructure(city) != null && startChunk.getStartForStructure(city).isValid(), "synthetic native ship start persisted through restart");
        require(markerChunk.getReferencesForStructure(city).contains(startPos.pack()), "marker chunk reference persisted through restart");
        require(level.getBlockState(marker.relative(facing().getOpposite())).is(Blocks.END_STONE_BRICKS)
                        && level.getBlockState(neighbor.relative(facing().getOpposite())).is(Blocks.END_STONE_BRICKS),
                "persisted fixture support blocks are present");
        snapshotForRestartCleanup();
        markerSupport = marker.relative(facing().getOpposite()); neighborSupport = neighbor.relative(facing().getOpposite());
        markerBlock = Blocks.AIR.defaultBlockState(); neighborBlock = Blocks.AIR.defaultBlockState();
        fixtureInstalled = true;
        markerFrame = addFrame(marker);
        replacementAtTick = ticks;
        checks.add("restart loaded synthetic ship start/reference and spawned replacement empty frame");
    }

    private void checkRestart() throws Exception {
        if (ticks - replacementAtTick < 40) return;
        require(markerFrame != null && markerFrame.getItem().isEmpty(), "SavedData claim survived process restart and blocked refill");
        checks.add("persisted end_ship_reward_claims prevented reward duplication after restart");
        Files.writeString(work.resolve("phase2.json"), json("PASS", checks, failures));
        finish();
    }

    private ItemFrame addFrame(BlockPos pos) {
        ItemFrame frame = new ItemFrame(level, pos, facing());
        frame.setItem(ItemStack.EMPTY, false);
        require(level.addFreshEntity(frame), "native ItemFrame added at " + pos);
        return frame;
    }

    private ItemFrame findFrame(BlockPos pos) {
        return level.getEntitiesOfClass(ItemFrame.class, new net.minecraft.world.phys.AABB(pos).inflate(1.0),
                e -> e.blockPosition().equals(pos) && e.getDirection() == facing()).stream().findFirst().orElse(null);
    }

    private Direction facing() { return Rotation.CLOCKWISE_90.rotate(Direction.SOUTH); }

    private void snapshotChunks() {
        oldStartStarts = new HashMap<>(startChunk.getAllStarts()); oldMarkerStarts = new HashMap<>(markerChunk.getAllStarts());
        oldStartRefs = copyRefs(startChunk.getAllReferences()); oldMarkerRefs = copyRefs(markerChunk.getAllReferences());
        var start = new StructureStart(city, startPos, 0, new PiecesContainer(List.of(fixturePiece)));
        require(start.isValid(), "synthetic native End City start is valid");
        startChunk.setStartForStructure(city, start);
        markerChunk.addReferenceForStructure(city, startPos.pack());
        startChunk.markUnsaved(); markerChunk.markUnsaved(); fixtureInstalled = true;
    }

    private Map<Structure, LongSet> copyRefs(Map<Structure, LongSet> source) {
        Map<Structure, LongSet> copy = new HashMap<>();
        source.forEach((key, value) -> copy.put(key, new LongOpenHashSet(value)));
        return copy;
    }

    private void snapshotForRestartCleanup() {
        oldStartStarts = new HashMap<>(startChunk.getAllStarts());
        oldMarkerStarts = new HashMap<>(markerChunk.getAllStarts());
        oldStartRefs = copyRefs(startChunk.getAllReferences());
        oldMarkerRefs = copyRefs(markerChunk.getAllReferences());
        require(oldStartStarts.get(city) != null && oldStartStarts.get(city).getChunkPos().equals(startPos),
                "restart cleanup owns the synthetic End City start");
        oldStartStarts.remove(city);
        LongSet markerRefs = oldMarkerRefs.get(city);
        require(markerRefs != null && markerRefs.contains(startPos.pack()), "restart cleanup owns the synthetic marker reference");
        markerRefs.remove(startPos.pack());
        if (markerRefs.isEmpty()) oldMarkerRefs.remove(city);
    }

    private void force(ChunkPos pos) {
        forced.computeIfAbsent(pos, p -> level.getForceLoadedChunks().contains(p.pack()));
        level.setChunkForced(pos.x(), pos.z(), true);
    }
    private void unforce(ChunkPos pos) {
        Boolean was = forced.remove(pos);
        if (was != null) level.setChunkForced(pos.x(), pos.z(), was);
    }
    private static ChunkPos chunkPos(BlockPos pos) { return new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4); }
    private LevelChunk chunk(ChunkPos pos) { return level.getChunk(pos.x(), pos.z()); }
    private boolean hasValidStart(LevelChunk chunk) {
        StructureStart start = chunk.getStartForStructure(city);
        return start != null && start.isValid();
    }

    private void restoreFixture() {
        if (level == null || !fixtureInstalled) return;
        if (markerFrame != null) markerFrame.discard(); if (neighborFrame != null) neighborFrame.discard();
        if (startChunk != null && oldStartStarts != null) {
            startChunk.setAllStarts(oldStartStarts); startChunk.setAllReferences(oldStartRefs); startChunk.markUnsaved();
        }
        if (markerChunk != null && oldMarkerStarts != null) {
            markerChunk.setAllStarts(oldMarkerStarts); markerChunk.setAllReferences(oldMarkerRefs); markerChunk.markUnsaved();
        }
        if (markerBlock != null) level.setBlock(markerSupport, markerBlock, 3);
        if (neighborBlock != null) level.setBlock(neighborSupport, neighborBlock, 3);
        fixtureInstalled = false;
    }
    private void releaseChunks() { if (level != null) forced.forEach((p, was) -> level.setChunkForced(p.x(), p.z(), was)); forced.clear(); }

    private void finish() {
        if (done) return; done = true;
        if (failures.isEmpty()) System.out.println("GV2_END_SHIP_REWARD " + json("PASS", checks, failures));
        else System.out.println("GV2_END_SHIP_REWARD " + json("FAIL", checks, failures));
        if (restart || !failures.isEmpty()) restoreFixture();
        releaseChunks();
        try { Files.createDirectories(work); Files.writeString(work.resolve(restart ? "phase2.json" : "phase1.json"), json(failures.isEmpty()?"PASS":"FAIL",checks,failures)); }
        catch (Exception e) { e.printStackTrace(); }
        if (server != null) server.halt(false);
    }
    private static String json(String status, List<String> checks, List<String> failures) {
        return new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status", status, "checks", checks, "failures", failures));
    }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private record Fixture(BlockPos marker, ChunkPos markerChunk, ChunkPos start, TemplateStructurePiece piece) { }
}
