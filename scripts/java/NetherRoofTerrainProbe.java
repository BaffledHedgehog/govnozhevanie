package dev.govnoshevanie2;

import dev.govnoshevanie2.terrainprobe.mixin.NetherRoofHoleTerrainProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Console-only fixture for native Nether roof terrain backfill and persistence. */
public final class NetherRoofTerrainProbe implements ModInitializer {
    private final Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel nether;
    private LevelChunk chunk;
    private BlockPos hole, empty, built, chest;
    private int emptyTop, builtTop, chestTop;
    private boolean forced, done, processedBefore;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> { server = s; try { setup(); } catch (Throwable t) { finish(t); } });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (!done) finish(new AssertionError("probe stopped early")); });
    }

    private void setup() {
        nether = server.getLevel(Level.NETHER);
        require(nether != null, "Nether level exists");
        long cellX = 1024 + Math.floorMod(System.nanoTime(), 256), cellZ = -2048;
        for (int attempt = 0; attempt < 64; attempt++) {
            BlockPos point = NetherRoofHoles.candidate(nether, cellX + attempt, cellZ);
            if (nether.getChunkSource().getChunkNow(point.getX() >> 4, point.getZ() >> 4) == null) {
                cellX += attempt; hole = point; break;
            }
        }
        require(hole != null, "selected an unloaded shaft chunk");
        int cx = hole.getX() >> 4, cz = hole.getZ() >> 4;
        long key = ChunkPos.pack(cx, cz);
        forced = !nether.getForceLoadedChunks().contains(key);
        if (forced) nether.setChunkForced(cx, cz, true);
        chunk = nether.getChunk(cx, cz);
        processedBefore = Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessed()));
        require(processedBefore, "native generation stamped the terrain pass");
        chooseColumns();
        clearColumn(empty, emptyTop); clearColumn(built, builtTop); clearColumn(chest, chestTop);
        for (int y = 123; y <= 127; y++) put(new BlockPos(hole.getX(), y, hole.getZ()), Blocks.BEDROCK.defaultBlockState());
        put(new BlockPos(hole.getX(), nether.getMaxY() - 2, hole.getZ()), Blocks.BEDROCK.defaultBlockState());
        put(new BlockPos(built.getX(), 130, built.getZ()), Blocks.OBSIDIAN.defaultBlockState());
        BlockPos chestPos = new BlockPos(chest.getX(), 130, chest.getZ());
        put(chestPos, Blocks.CHEST.defaultBlockState());
        require(nether.getBlockEntity(chestPos) instanceof ChestBlockEntity, "native chest BE created");
        ((Container)nether.getBlockEntity(chestPos)).setItem(0, new ItemStack(Items.DIAMOND, 17));

        AttachmentTarget target = (AttachmentTarget)chunk;
        target.removeAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessed());
        NetherRoofDynamicTerrain.clearOwnership(chunk, built.getX(), built.getZ());
        NetherRoofDynamicTerrain.clearOwnership(chunk, chest.getX(), chest.getZ());
        ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(nether, chunk, false);

        for (int y = 128; y <= emptyTop; y++)
            require(chunk.getBlockState(new BlockPos(empty.getX(), y, empty.getZ())).is(Blocks.BEDROCK),
                    "air-only column backfilled with bedrock");
        require(chunk.getBlockState(new BlockPos(built.getX(), 130, built.getZ())).is(Blocks.OBSIDIAN),
                "pre-existing non-air column preserved");
        require(nether.getBlockEntity(chestPos) instanceof ChestBlockEntity
                        && ((Container)nether.getBlockEntity(chestPos)).countItem(Items.DIAMOND) == 17,
                "chest and all 17 diamonds preserved");
        require(NetherRoofHoles.isHole(nether, hole.getX(), hole.getZ()), "shaft is air from Y=123 through maxY-1");
        var chunkNbt = SerializableChunkData.copyOf(nether, chunk).write();
        String ownerKey = "govnoshevanie2:nether_roof_owned_columns";
        var ownerNbt = chunkNbt.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY).getListOrEmpty(ownerKey);
        require(ownerNbt.size() == 256, "native chunk NBT serializes 256 column ownership entries");
        check("backfill-air-only"); check("preserve-nonair-column"); check("preserve-chest-17-diamonds");
        check("full-shaft-open"); check("ownership-nbt-serialized");

        BlockPos marker = new BlockPos(empty.getX(), emptyTop + 1, empty.getZ());
        put(marker, Blocks.DIAMOND_BLOCK.defaultBlockState());
        ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(nether, chunk, false);
        require(chunk.getBlockState(marker).is(Blocks.DIAMOND_BLOCK), "processed chunk does not regenerate on later load");
        check("one-shot-backfill");
        finish(null);
    }

    private void chooseColumns() {
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        var choices = new ArrayList<BlockPos>();
        for (int dx = 0; dx < 16; dx++) for (int dz = 0; dz < 16; dz++) {
            int x = minX + dx, z = minZ + dz;
            if (x == hole.getX() && z == hole.getZ() || LostEngineerHouse.protectsRoofColumn(nether, x, z)
                    || NetherRoofTerrainRules.isSpikeColumn(nether.getSeed(), x, z, nether.getMaxY())) continue;
            int top = NetherRoofTerrainRules.surfaceY(nether.getSeed(), x, z, nether.getMaxY());
            boolean clean = true;
            for (int y = 128; y < nether.getMaxY(); y++) {
                BlockState state = chunk.getBlockState(new BlockPos(x, y, z));
                if (y <= top ? !(state.isAir() || state.is(Blocks.BEDROCK)) : !state.isAir()) { clean = false; break; }
            }
            if (!clean) continue;
            choices.add(new BlockPos(x, 128, z));
        }
        require(choices.size() >= 3, "three non-house ordinary columns available");
        empty = choices.get(0); built = choices.get(1); chest = choices.get(2);
        emptyTop = NetherRoofTerrainRules.surfaceY(nether.getSeed(), empty.getX(), empty.getZ(), nether.getMaxY());
        builtTop = NetherRoofTerrainRules.surfaceY(nether.getSeed(), built.getX(), built.getZ(), nether.getMaxY());
        chestTop = NetherRoofTerrainRules.surfaceY(nether.getSeed(), chest.getX(), chest.getZ(), nether.getMaxY());
    }

    private void clearColumn(BlockPos column, int top) {
        for (int y = 128; y <= Math.max(top + 1, 131); y++) put(new BlockPos(column.getX(), y, column.getZ()), Blocks.AIR.defaultBlockState());
    }
    private void put(BlockPos pos, BlockState state) {
        saved.putIfAbsent(pos, nether.getBlockState(pos));
        nether.setBlock(pos, state, Block.UPDATE_ALL);
    }
    private void check(String check) { checks.add(check); }
    private static void require(boolean valid, String message) { if (!valid) throw new AssertionError(message); }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        try {
            if (chest != null && nether.getBlockEntity(new BlockPos(chest.getX(), 130, chest.getZ())) instanceof Container container)
                container.clearContent();
            for (var entry : saved.entrySet()) nether.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
            if (chunk != null) {
                if (empty != null) NetherRoofDynamicTerrain.markInitial(chunk, empty.getX(), empty.getZ(), emptyTop, false);
                if (built != null) NetherRoofDynamicTerrain.markInitial(chunk, built.getX(), built.getZ(), builtTop, false);
                if (chest != null) NetherRoofDynamicTerrain.markInitial(chunk, chest.getX(), chest.getZ(), chestTop, false);
                if (hole != null) NetherRoofDynamicTerrain.clearOwnership(chunk, hole.getX(), hole.getZ());
                if (processedBefore) ((AttachmentTarget)chunk).setAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessed(), true);
                chunk.markUnsaved();
            }
            if (forced && hole != null) nether.setChunkForced(hole.getX() >> 4, hole.getZ() >> 4, false);
        } catch (Throwable cleanup) { if (failure == null) failure = cleanup; else failure.addSuppressed(cleanup); }
        if (failure != null) failure.printStackTrace();
        var report = new com.google.gson.JsonObject();
        report.addProperty("status", failure == null ? "PASS" : "FAIL");
        report.add("checks", new com.google.gson.Gson().toJsonTree(checks));
        report.add("failures", new com.google.gson.Gson().toJsonTree(
                failure == null ? List.of() : List.of(failure.toString())));
        String path = System.getProperty("gv2.edgeReport");
        if (path != null) try { Files.writeString(Path.of(path), report.toString(), StandardCharsets.UTF_8); }
        catch (Exception writeFailure) { writeFailure.printStackTrace(); }
    }
}
