package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.AABB;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native-template dispatch, deterministic candidate and roof placement regression. */
public final class LostEngineerHouseProbe implements ModInitializer {
    private static final long CELL_X = 61, CELL_Z = -73;
    private static final long SECOND_CELL_X = 62;
    private final Map<String, Object> report = new LinkedHashMap<>();
    private ServerLevel nether;
    private BlockPos origin;
    private BlockPos roofCheck;
    private BlockState roofState;
    private BlockPos secondOrigin;
    private BlockPos secondRoofCheck;
    private int ticks;
    private boolean done;
    private final Map<Long,Boolean> forced = new LinkedHashMap<>();

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                nether = server.getLevel(Level.NETHER);
                require(nether != null, "Nether level exists");
                checkRegionDensity();
                checkLegacyClaims();
                long seed = nether.getSeed();
                BlockPos candidate = LostEngineerHouse.candidate(seed, CELL_X, CELL_Z);
                require(candidate.equals(LostEngineerHouse.candidate(seed, CELL_X, CELL_Z)), "candidate deterministic");
                require(!candidate.equals(LostEngineerHouse.candidate(seed, CELL_X, CELL_Z + 1)), "neighboring cell differs");
                require(LostEngineerHouse.candidate(seed, -1, -2).getX() >= -512
                        && LostEngineerHouse.candidate(seed, -1, -2).getX() < 0, "negative cell floor mapping");
                var template = server.getStructureTemplateManager().get(Govnoshevanie2.id("lost_engineer_house")).orElseThrow();
                CompoundTag data = template.save(new CompoundTag());
                var size = data.getListOrEmpty("size");
                int height = size.getIntOr(1, 0);
                require(height > 0, "template has positive height");
                origin = new BlockPos(candidate.getX(), 128 - height, candidate.getZ());
                var entities = data.getListOrEmpty("entities");
                require(entities.size() == 1, "house keeps its single supplied villager");
                var villager = entities.getCompoundOrEmpty(0).getCompoundOrEmpty("nbt");
                require(!villager.contains("UUID"), "source world UUID removed while preserving villager variant data");
                var villagerData = villager.getCompoundOrEmpty("VillagerData");
                require("minecraft:toolsmith".equals(villagerData.getStringOr("profession", ""))
                        && "minecraft:snow".equals(villagerData.getStringOr("type", "")), "villager profession and biome type preserved");
                require(villager.getCompoundOrEmpty("fabric:attachments").getBooleanOr("govnoshevanie2:lost_engineer", false),
                        "persistent lost-engineer attachment preserved");
                var attachments = villager.getCompoundOrEmpty("fabric:attachments");
                require(!attachments.contains("govnoshevanie2:distance_mob_spawn_distance")
                        && !attachments.contains("govnoshevanie2:distance_mob_equipment_processed"),
                        "world-specific spawn-distance caches removed");
                var blocks = data.getListOrEmpty("blocks");
                var palette = data.getListOrEmpty("palette");
                int highest = Integer.MIN_VALUE;
                CompoundTag top = null;
                for (int i = 0; i < blocks.size(); i++) {
                    CompoundTag block = blocks.getCompoundOrEmpty(i);
                    int y = block.getListOrEmpty("pos").getIntOr(1, 0);
                    if (y > highest) { highest = y; top = block; }
                }
                require(top != null && highest == height - 1, "template roof reaches top Y");
                var state = NbtUtils.readBlockState(nether.holderLookup(Registries.BLOCK), palette.getCompoundOrEmpty(top.getIntOr("state", -1)));
                var local = top.getListOrEmpty("pos");
                roofCheck = origin.offset(local.getIntOr(0, 0), local.getIntOr(1, 0), local.getIntOr(2, 0));
                roofState = state;
                require(roofCheck.getY() == 127, "roof target is Y=127");
                BlockPos secondCandidate = LostEngineerHouse.candidate(seed, SECOND_CELL_X, CELL_Z);
                secondOrigin = new BlockPos(secondCandidate.getX(), origin.getY(), secondCandidate.getZ());
                secondRoofCheck = secondOrigin.offset(local.getIntOr(0, 0), local.getIntOr(1, 0), local.getIntOr(2, 0));
                for (var start : List.of(origin,secondOrigin))
                    for(int cx=start.getX()>>4;cx<=(start.getX()+11)>>4;cx++)
                        for(int cz=start.getZ()>>4;cz<=(start.getZ()+11)>>4;cz++) {
                            long packed=net.minecraft.world.level.ChunkPos.pack(cx,cz);
                            forced.put(packed,nether.getForceLoadedChunks().contains(packed));
                            nether.setChunkForced(cx,cz,true);
                        }
                // This new deterministic cell candidate fires the same native chunk-load path as old terrain.
                nether.getChunk(candidate.getX() >> 4, candidate.getZ() >> 4);
                nether.getChunk(secondCandidate.getX() >> 4, secondCandidate.getZ() >> 4);
                ServerTickEvents.END_SERVER_TICK.register(ticked -> {
                    if (done || ticked != server || ++ticks < 80) return;
                    done = true;
                    try {
                        require(LostEngineerHouse.wasPlaced(nether, CELL_X, CELL_Z), "candidate chunk dispatch completed and claim persisted");
                        require(LostEngineerHouse.wasPlaced(nether, SECOND_CELL_X, CELL_Z), "second independent cell claim persisted");
                        require(nether.getBlockState(roofCheck).equals(roofState), "native structure placement put template roof block at Y=127");
                        require(nether.getBlockState(secondRoofCheck).equals(roofState), "second native structure roof block at Y=127");
                        var firstEngineers = nether.getEntitiesOfClass(Villager.class,
                                new AABB(origin.getX(), origin.getY(), origin.getZ(), origin.getX() + 12, 128, origin.getZ() + 12), LostEngineer::isEngineer);
                        var secondEngineers = nether.getEntitiesOfClass(Villager.class,
                                new AABB(secondOrigin.getX(), secondOrigin.getY(), secondOrigin.getZ(), secondOrigin.getX() + 12, 128, secondOrigin.getZ() + 12), LostEngineer::isEngineer);
                        require(firstEngineers.size() == 1 && secondEngineers.size() == 1, "native placement creates one marked engineer per house");
                        require(!firstEngineers.getFirst().getUUID().equals(secondEngineers.getFirst().getUUID()), "each placed engineer receives a unique entity UUID");
                        report.put("status", "PASS");
                    } catch (Throwable error) {
                        report.put("status", "FAIL"); report.put("error", error.toString());
                    }
                    writeReport();
                });
            } catch (Throwable error) {
                report.put("status", "FAIL"); report.put("error", error.toString());
                writeReport();
            }
        });
    }

    private void require(boolean valid, String check) {
        @SuppressWarnings("unchecked") List<String> checks = (List<String>) report.computeIfAbsent("checks", ignored -> new ArrayList<String>());
        checks.add((valid ? "PASS " : "FAIL ") + check);
        if (!valid) throw new IllegalStateException(check);
    }

    private void checkRegionDensity() {
        for (long seed : new long[]{0, 123, -1, Long.MAX_VALUE}) {
            var positions = new java.util.HashSet<BlockPos>();
            for (int regionX = -4; regionX < 4; regionX++) for (int regionZ = -4; regionZ < 4; regionZ++) {
                BlockPos at = LostEngineerHouse.candidate(seed, regionX, regionZ);
                if (Math.floorDiv(at.getX(), 512) != regionX || Math.floorDiv(at.getZ(), 512) != regionZ)
                    throw new AssertionError("candidate left its 512-block region: " + seed + " / " + regionX + "," + regionZ);
                if (!positions.add(at)) throw new AssertionError("duplicate region candidate");
            }
            require(positions.size() == 64, "one distinct house candidate per region across negative and positive coordinates");
        }
        var oldArea = new java.util.HashSet<BlockPos>();
        for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) oldArea.add(LostEngineerHouse.candidate(123, x, z));
        require(oldArea.size() == 16 && oldArea.stream().allMatch(at -> at.getX() >= 0 && at.getX() < 2048
                && at.getZ() >= 0 && at.getZ() < 2048), "old 2048-square area now contains sixteen distinct regional candidates");
    }

    private void checkLegacyClaims() {
        // Golden regions reconstructed from the shipped 2048-cell algorithm, including signed coordinates/seeds.
        long[][] cases = {{0,0,0,2,3}, {0,1,-1,7,-3}, {123,-1,-2,-4,-5}, {2468,12,-34,50,-133},
                {-1,-17,9,-67,37}, {Long.MAX_VALUE,61,-73,246,-289}};
        for (long[] sample : cases) {
            long oldKey = net.minecraft.world.level.ChunkPos.pack((int)sample[1], (int)sample[2]);
            long newKey = net.minecraft.world.level.ChunkPos.pack((int)sample[3], (int)sample[4]);
            var legacy = new net.minecraft.nbt.ListTag();legacy.add(net.minecraft.nbt.LongTag.valueOf(oldKey));
            var decoded = LostEngineerHouse.Claims.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, legacy).getOrThrow();
            require(decoded.placed.isEmpty() && decoded.legacyCells.contains(oldKey), "native codec recognizes old 2048-cell claim list");
            var pending = LostEngineerHouse.Claims.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, decoded).getOrThrow();
            decoded = LostEngineerHouse.Claims.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, pending).getOrThrow();
            require(decoded.legacyCells.contains(oldKey), "saving before lazy migration preserves legacy claims");
            decoded.migrate(sample[0]);
            require(decoded.placed.equals(java.util.Set.of(newKey)) && decoded.legacyCells.isEmpty(),
                    "old house preserved by its actual 512-region, not numerical old-cell key: " + sample[1] + "," + sample[2]);
            require(!decoded.placed.contains(oldKey), "old numerical cell key no longer blocks an unrelated region");
            var saved = LostEngineerHouse.Claims.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, decoded).getOrThrow();
            require(saved instanceof CompoundTag tag && tag.contains("regions"), "migrated claims save in explicit regional format");
            var restored = LostEngineerHouse.Claims.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, saved).getOrThrow();
            restored.migrate(sample[0]);
            require(restored.placed.equals(decoded.placed) && restored.legacyCells.isEmpty(), "reload cannot reinterpret regional claims as legacy cells");
            long other = net.minecraft.world.level.ChunkPos.pack(20000, -20000);
            var mixed = new LostEngineerHouse.Claims(List.of(other), List.of(oldKey));mixed.migrate(sample[0]);
            require(mixed.placed.equals(java.util.Set.of(other,newKey)), "migration retains already recorded new regional houses");
        }
    }

    private void writeReport() {
        if(nether!=null)for(var entry:forced.entrySet())if(!entry.getValue())nether.setChunkForced(
                net.minecraft.world.level.ChunkPos.getX(entry.getKey()),net.minecraft.world.level.ChunkPos.getZ(entry.getKey()),false);
        try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(report)); }
        catch (Exception error) { throw new RuntimeException(error); }
        System.out.println("LOST_ENGINEER_HOUSE_PROBE " + new Gson().toJson(report));
    }
}
