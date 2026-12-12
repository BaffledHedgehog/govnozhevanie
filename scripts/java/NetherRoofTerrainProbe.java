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
    private BlockPos hole, empty, built, chest, mushroom, mushroomHigh, mushroomNeighbor, houseRoof;
    private int emptyTop, builtTop, chestTop, mushroomTop, mushroomHighTop, mushroomNeighborTop, chestDisplacedY;
    private boolean forced, done, processedBefore, processedV3Before;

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
        drainPendingUntilV4Processed();
        processedBefore = Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4()));
        processedV3Before = Boolean.TRUE.equals(((AttachmentTarget)chunk).getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessed()));
        require(processedBefore, "native generation stamped the v4 terrain pass");
        chooseColumns();
        clearColumn(empty, emptyTop); clearColumn(built, builtTop); clearColumn(chest, chestTop); clearColumn(mushroom, mushroomTop);
        clearColumn(mushroomHigh, mushroomHighTop); clearColumn(mushroomNeighbor, mushroomNeighborTop);
        int fixtureX = Integer.MIN_VALUE, fixtureZ = Integer.MIN_VALUE;
        for (int dx = 0; dx < 16 && fixtureX == Integer.MIN_VALUE; dx++) for (int dz = 0; dz < 16; dz++) {
            int x = chunk.getPos().getMinBlockX() + dx, z = chunk.getPos().getMinBlockZ() + dz;
            if (hole.getX() == x && hole.getZ() == z || empty.getX() == x && empty.getZ() == z
                    || built.getX() == x && built.getZ() == z || chest.getX() == x && chest.getZ() == z
                    || mushroom.getX() == x && mushroom.getZ() == z
                    || mushroomHigh.getX() == x && mushroomHigh.getZ() == z
                    || mushroomNeighbor.getX() == x && mushroomNeighbor.getZ() == z) continue;
            fixtureX = x; fixtureZ = z; break;
        }
        houseRoof = new BlockPos(fixtureX, 127, fixtureZ);
        put(houseRoof, Blocks.OAK_PLANKS.defaultBlockState());
        put(houseRoof.above(), Blocks.OAK_PLANKS.defaultBlockState());
        put(houseRoof.above(2), Blocks.AIR.defaultBlockState());
        NetherRoofDynamicTerrain.clearOwnership(chunk, fixtureX, fixtureZ);
        require(NetherRoofHoles.initializeRoofBase(chunk, fixtureX, fixtureZ, true, false) == 127
                        && NetherRoofDisplacement.raiseHouseRoof(nether, chunk, fixtureX, fixtureZ)
                        && chunk.getBlockState(houseRoof).is(Blocks.OAK_PLANKS)
                        && chunk.getBlockState(houseRoof.above()).is(Blocks.BEDROCK)
                        && chunk.getBlockState(houseRoof.above(2)).is(Blocks.OAK_PLANKS),
                "initial terrain rises above a house roof at Y127 without replacing its blocks");
        check("house-roof-preserved-at-127");
        // A v3 chunk already has its lower shaft cleared; the repair must not
        // overwrite later player edits there. Only obstruct its new upper span.
        put(new BlockPos(hole.getX(), nether.getMaxY() - 2, hole.getZ()), Blocks.BEDROCK.defaultBlockState());
        put(new BlockPos(built.getX(), 130, built.getZ()), Blocks.OBSIDIAN.defaultBlockState());
        BlockPos chestPos = new BlockPos(chest.getX(), 130, chest.getZ());
        put(chestPos, Blocks.CHEST.defaultBlockState());
        require(nether.getBlockEntity(chestPos) instanceof ChestBlockEntity, "native chest BE created");
        ((Container)nether.getBlockEntity(chestPos)).setItem(0, new ItemStack(Items.DIAMOND, 17));
        put(new BlockPos(mushroom.getX(), 126, mushroom.getZ()), Blocks.BEDROCK.defaultBlockState());
        put(new BlockPos(mushroom.getX(), 127, mushroom.getZ()), Blocks.BROWN_MUSHROOM.defaultBlockState());
        put(new BlockPos(mushroomNeighbor.getX(), 126, mushroomNeighbor.getZ()), Blocks.BEDROCK.defaultBlockState());
        put(new BlockPos(mushroomNeighbor.getX(), 127, mushroomNeighbor.getZ()), Blocks.RED_MUSHROOM.defaultBlockState());
        put(new BlockPos(mushroomHigh.getX(), 127, mushroomHigh.getZ()), Blocks.BEDROCK.defaultBlockState());
        put(new BlockPos(mushroomHigh.getX(), 128, mushroomHigh.getZ()), Blocks.BROWN_MUSHROOM.defaultBlockState());

        AttachmentTarget target = (AttachmentTarget)chunk;
        target.setAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessed(), true); // emulate an already-completed v3 chunk
        target.removeAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4());
        NetherRoofDynamicTerrain.clearOwnership(chunk, empty.getX(), empty.getZ());
        NetherRoofDynamicTerrain.clearOwnership(chunk, built.getX(), built.getZ());
        NetherRoofDynamicTerrain.clearOwnership(chunk, chest.getX(), chest.getZ());
        NetherRoofDynamicTerrain.clearOwnership(chunk, mushroom.getX(), mushroom.getZ());
        NetherRoofDynamicTerrain.clearOwnership(chunk, mushroomHigh.getX(), mushroomHigh.getZ());
        NetherRoofDynamicTerrain.clearOwnership(chunk, mushroomNeighbor.getX(), mushroomNeighbor.getZ());
        ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(nether, chunk, false);
        drainPendingUntilV4Processed();
        require(Boolean.TRUE.equals(target.getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessed()))
                        && Boolean.TRUE.equals(target.getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4())),
                "v3-marked legacy chunks run the v4 repair pass once");

        for (int y = 128; y <= emptyTop; y++)
            require(chunk.getBlockState(new BlockPos(empty.getX(), y, empty.getZ())).is(Blocks.BEDROCK),
                    "air-only column backfilled with bedrock");
        int builtDisplacedY = Math.max(builtTop, 130) + 1;
        require(chunk.getBlockState(new BlockPos(built.getX(), builtDisplacedY, built.getZ())).is(Blocks.OBSIDIAN),
                "pre-existing block is displaced above the completed roof: expected="+builtDisplacedY
                        +" roof="+NetherRoofDynamicTerrain.ownedTop(chunk,built.getX(),built.getZ())
                        +" column="+columnContents(built));
        chestDisplacedY = Math.max(chestTop, 130) + 1;
        BlockPos movedChest = new BlockPos(chest.getX(), chestDisplacedY, chest.getZ());
        require(nether.getBlockEntity(movedChest) instanceof ChestBlockEntity
                        && ((Container)nether.getBlockEntity(movedChest)).countItem(Items.DIAMOND) == 17,
                "displaced chest retains all 17 diamonds");
        int chestRoof = Math.max(chestTop, 130);
        require(NetherRoofDisplacement.lower(nether, chunk, chest.getX(), chest.getZ(), chestRoof, chestRoof - 1),
                "falling roof returns the owned chest through the native block entity transaction");
        chestDisplacedY = chestRoof;
        BlockPos restoredChest = new BlockPos(chest.getX(), chestDisplacedY, chest.getZ());
        require(nether.getBlockEntity(restoredChest) instanceof ChestBlockEntity
                        && ((Container)nether.getBlockEntity(restoredChest)).countItem(Items.DIAMOND) == 17,
                "downward displacement preserves chest inventory");
        int mushroomDisplacedY = mushroomTop + 1;
        require(chunk.getBlockState(new BlockPos(mushroom.getX(), mushroomDisplacedY, mushroom.getZ())).is(Blocks.BROWN_MUSHROOM)
                        && chunk.getBlockState(new BlockPos(mushroom.getX(), mushroomDisplacedY - 1, mushroom.getZ())).is(Blocks.BEDROCK),
                "mushroom at Y127 over bedrock Y126 moves above the filled terrain");
        require(chunk.getBlockState(new BlockPos(mushroomNeighbor.getX(), mushroomNeighborTop + 1, mushroomNeighbor.getZ())).is(Blocks.RED_MUSHROOM)
                        && chunk.getBlockState(new BlockPos(mushroomHigh.getX(), mushroomHighTop + 1, mushroomHigh.getZ())).is(Blocks.BROWN_MUSHROOM),
                "Y128 mushroom over bedrock Y127 and adjacent plant are pushed above the field");
        require(chunk.getBlockState(new BlockPos(mushroom.getX(), 127, mushroom.getZ())).is(Blocks.BEDROCK)
                        && chunk.getBlockState(new BlockPos(mushroomHigh.getX(), 127, mushroomHigh.getZ())).is(Blocks.BEDROCK),
                "legacy roof gaps are filled at Y127");
        require(NetherRoofDisplacement.lower(nether,chunk,mushroom.getX(),mushroom.getZ(),mushroomTop,mushroomTop-1)
                        &&chunk.getBlockState(new BlockPos(mushroom.getX(),mushroomDisplacedY-1,mushroom.getZ())).is(Blocks.BROWN_MUSHROOM)
                        &&chunk.getBlockState(new BlockPos(mushroom.getX(),mushroomDisplacedY-2,mushroom.getZ())).is(Blocks.BEDROCK),
                "falling waves return the mushroom and its support without breaking the plant");
        require(NetherRoofHoles.isHole(nether, hole.getX(), hole.getZ()), "shaft is air from Y=123 through maxY-1");
        var chunkNbt = SerializableChunkData.copyOf(nether, chunk).write();
        String ownerKey = "govnoshevanie2:nether_roof_owned_columns";
        var ownerNbt = chunkNbt.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY).getListOrEmpty(ownerKey);
        require(ownerNbt.size() == 256, "native chunk NBT serializes 256 column ownership entries");
        String displacedKey = "govnoshevanie2:nether_roof_displaced_blocks";
        var displacedNbt = chunkNbt.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY).getListOrEmpty(displacedKey);
        require(!displacedNbt.isEmpty(), "native chunk NBT persists positions carried by roof waves");
        check("backfill-air-only"); check("displace-obsidian"); check("displace-chest-inventory"); check("displace-mushroom-126-and-127");
        check("full-shaft-open"); check("ownership-nbt-serialized");

        int crest=emptyTop+2;
        put(new BlockPos(empty.getX(),crest-1,empty.getZ()),Blocks.BEDROCK.defaultBlockState());
        put(new BlockPos(empty.getX(),crest,empty.getZ()),Blocks.BEDROCK.defaultBlockState());
        NetherRoofDynamicTerrain.markInitial(chunk,empty.getX(),empty.getZ(),crest,false);
        target.removeAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4());
        ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(nether,chunk,false);
        drainPendingUntilV4Processed();
        require(NetherRoofDynamicTerrain.ownedTop(chunk,empty.getX(),empty.getZ())==crest
                        &&chunk.getBlockState(new BlockPos(empty.getX(),crest,empty.getZ())).is(Blocks.BEDROCK),
                "migration preserves an existing wave crest above the static baseline");
        check("migration-preserves-wave-crest");

        BlockPos marker = new BlockPos(empty.getX(), emptyTop + 1, empty.getZ());
        put(marker, Blocks.DIAMOND_BLOCK.defaultBlockState());
        ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(nether, chunk, false);
        drainPendingUntilV4Processed();
        require(chunk.getBlockState(marker).is(Blocks.DIAMOND_BLOCK), "v4 processed chunk does not regenerate on later load");
        check("v4-one-shot-backfill");
        finish(null);
    }

    private List<String> columnContents(BlockPos base) {
        var result=new ArrayList<String>();
        for(int y=128;y<150;y++) {
            var state=chunk.getBlockState(new BlockPos(base.getX(),y,base.getZ()));
            if(!state.isAir())result.add(y+":"+state);
        }
        return result;
    }

    private void drainPendingUntilV4Processed() {
        AttachmentTarget target = (AttachmentTarget) chunk;
        for (int call = 0; call < 2048; call++) {
            if (Boolean.TRUE.equals(target.getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4()))) return;
            NetherRoofHoleTerrainProbeAccess.gv2$processPending(nether);
        }
        require(Boolean.TRUE.equals(target.getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4())),
                "queued v4 terrain work completes within the bounded probe drain");
    }

    private void chooseColumns() {
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        var choices = new ArrayList<BlockPos>();
        for (int dx = 0; dx < 16; dx++) for (int dz = 0; dz < 16; dz++) {
            int x = minX + dx, z = minZ + dz;
            if (x == hole.getX() && z == hole.getZ() || LostEngineerHouse.protectsRoofColumn(nether, x, z)
                    || NetherRoofTerrainRules.isSpikeColumn(nether.getSeed(), x, z, nether.getMaxY())) continue;
            int top = NetherRoofTerrainRules.surfaceY(nether.getSeed(), x, z, nether.getMaxY());
            if (top < 130) continue;
            boolean clean = true;
            for (int y = 128; y < nether.getMaxY(); y++) {
                BlockState state = chunk.getBlockState(new BlockPos(x, y, z));
                if (y <= top ? !(state.isAir() || state.is(Blocks.BEDROCK)) : !state.isAir()) { clean = false; break; }
            }
            if (!clean) continue;
            choices.add(new BlockPos(x, 128, z));
        }
        require(choices.size() >= 6, "six non-house ordinary columns available");
        empty = choices.get(0); built = choices.get(1); chest = choices.get(2);
        mushroom = mushroomNeighbor = mushroomHigh = null;
        for (BlockPos low : choices) {
            if (sameColumn(low, empty) || sameColumn(low, built) || sameColumn(low, chest)) continue;
            for (BlockPos neighbor : choices) {
                if (Math.abs(low.getX() - neighbor.getX()) + Math.abs(low.getZ() - neighbor.getZ()) != 1
                        || sameColumn(neighbor, empty) || sameColumn(neighbor, built) || sameColumn(neighbor, chest)) continue;
                for (BlockPos high : choices) {
                    if (sameColumn(high, empty) || sameColumn(high, built) || sameColumn(high, chest)
                            || sameColumn(high, low) || sameColumn(high, neighbor)) continue;
                    mushroom = low; mushroomNeighbor = neighbor; mushroomHigh = high;
                    break;
                }
                if (mushroomNeighbor != null) break;
            }
            if (mushroomNeighbor != null) break;
        }
        require(mushroom != null && mushroomNeighbor != null && mushroomHigh != null,
                "three distinct ordinary columns include an adjacent plant fixture");
        emptyTop = NetherRoofTerrainRules.surfaceY(nether.getSeed(), empty.getX(), empty.getZ(), nether.getMaxY());
        builtTop = NetherRoofTerrainRules.surfaceY(nether.getSeed(), built.getX(), built.getZ(), nether.getMaxY());
        chestTop = NetherRoofTerrainRules.surfaceY(nether.getSeed(), chest.getX(), chest.getZ(), nether.getMaxY());
        mushroomTop = NetherRoofTerrainRules.surfaceY(nether.getSeed(), mushroom.getX(), mushroom.getZ(), nether.getMaxY());
        mushroomHighTop = NetherRoofTerrainRules.surfaceY(nether.getSeed(), mushroomHigh.getX(), mushroomHigh.getZ(), nether.getMaxY());
        mushroomNeighborTop = NetherRoofTerrainRules.surfaceY(nether.getSeed(), mushroomNeighbor.getX(), mushroomNeighbor.getZ(), nether.getMaxY());
    }

    private void clearColumn(BlockPos column, int top) {
        for (int y = 128; y <= Math.max(top + 4, 134); y++) put(new BlockPos(column.getX(), y, column.getZ()), Blocks.AIR.defaultBlockState());
    }
    private static boolean sameColumn(BlockPos first, BlockPos second) {
        return first.getX() == second.getX() && first.getZ() == second.getZ();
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
            int movedChestY = chest == null ? 130 : (chestDisplacedY == 0 ? Math.max(chestTop, 130) + 1 : chestDisplacedY);
            if (chest != null && nether.getBlockEntity(new BlockPos(chest.getX(), movedChestY, chest.getZ())) instanceof Container container)
                container.clearContent();
            for (var entry : saved.entrySet()) nether.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
            if (chunk != null) {
                if (empty != null) NetherRoofDynamicTerrain.markInitial(chunk, empty.getX(), empty.getZ(), emptyTop, false);
                if (built != null) NetherRoofDynamicTerrain.markInitial(chunk, built.getX(), built.getZ(), builtTop, false);
                if (chest != null) NetherRoofDynamicTerrain.markInitial(chunk, chest.getX(), chest.getZ(), chestTop, false);
                if (mushroom != null) NetherRoofDynamicTerrain.markInitial(chunk, mushroom.getX(), mushroom.getZ(), mushroomTop, false);
                if (mushroomHigh != null) NetherRoofDynamicTerrain.markInitial(chunk, mushroomHigh.getX(), mushroomHigh.getZ(), mushroomHighTop, false);
                if (mushroomNeighbor != null) NetherRoofDynamicTerrain.markInitial(chunk, mushroomNeighbor.getX(), mushroomNeighbor.getZ(), mushroomNeighborTop, false);
                if (houseRoof != null) NetherRoofDynamicTerrain.clearOwnership(chunk, houseRoof.getX(), houseRoof.getZ());
                if (empty != null) NetherRoofDisplacement.clearDisplacedColumn(nether, empty.getX(), empty.getZ());
                if (built != null) NetherRoofDisplacement.clearDisplacedColumn(nether, built.getX(), built.getZ());
                if (chest != null) NetherRoofDisplacement.clearDisplacedColumn(nether, chest.getX(), chest.getZ());
                if (mushroom != null) NetherRoofDisplacement.clearDisplacedColumn(nether, mushroom.getX(), mushroom.getZ());
                if (mushroomHigh != null) NetherRoofDisplacement.clearDisplacedColumn(nether, mushroomHigh.getX(), mushroomHigh.getZ());
                if (mushroomNeighbor != null) NetherRoofDisplacement.clearDisplacedColumn(nether, mushroomNeighbor.getX(), mushroomNeighbor.getZ());
                if (houseRoof != null) NetherRoofDisplacement.clearDisplacedColumn(nether, houseRoof.getX(), houseRoof.getZ());
                if (hole != null) NetherRoofDynamicTerrain.clearOwnership(chunk, hole.getX(), hole.getZ());
                if (processedBefore) ((AttachmentTarget)chunk).setAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4(), true);
                else ((AttachmentTarget)chunk).removeAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4());
                if (processedV3Before) ((AttachmentTarget)chunk).setAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessed(), true);
                else ((AttachmentTarget)chunk).removeAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessed());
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
