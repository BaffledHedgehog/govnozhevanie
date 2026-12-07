package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Startup header backfill handles old unloaded terrain and retains a single house after another restart. */
public final class LostEngineerHouseBackfillProbe implements ModInitializer {
    private final Map<Long,Boolean> forced = new LinkedHashMap<>();
    private static final long CELL_X = Long.getLong("gv2.houseCellX", 64L);
    private static final long CELL_Z = Long.getLong("gv2.houseCellZ", -73L);
    private static final boolean PREPARE = Boolean.getBoolean("gv2.houseBackfillPrepare");
    private static final boolean REPEAT = Boolean.getBoolean("gv2.houseBackfillRepeat");
    private final Map<String, Object> report = new LinkedHashMap<>();
    private ServerLevel level;
    private BlockPos candidate, origin, roof;
    private BlockState roofState;
    private long started;
    private long claimObservedTick = Long.MIN_VALUE;
    private boolean done, verificationChunksLoaded;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> begin(server));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void begin(MinecraftServer server) {
        try {
            level = server.getLevel(Level.NETHER);
            require(level != null, "Nether level exists");
            candidate = LostEngineerHouse.candidate(level.getSeed(), CELL_X, CELL_Z);
            var template = server.getStructureTemplateManager().get(Govnoshevanie2.id("lost_engineer_house")).orElseThrow();
            CompoundTag data = template.save(new CompoundTag());
            int height = data.getListOrEmpty("size").getIntOr(1, 0);
            require(height == 13, "expected supplied 13-block-tall house");
            origin = new BlockPos(candidate.getX(), 128 - height, candidate.getZ());
            var blocks = data.getListOrEmpty("blocks");
            var palette = data.getListOrEmpty("palette");
            CompoundTag roofBlock = null;
            for (int i = 0; i < blocks.size(); i++) {
                CompoundTag block = blocks.getCompoundOrEmpty(i);
                var pos = block.getListOrEmpty("pos");
                if (pos.getIntOr(0, -1) == 0 && pos.getIntOr(1, -1) == height - 1
                        && pos.getIntOr(2, -1) == 0) { roofBlock = block; break; }
            }
            require(roofBlock != null, "candidate x/z is a named top-roof template position");
            roofState = NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK),
                    palette.getCompoundOrEmpty(roofBlock.getIntOr("state", -1)));
            roof = origin.offset(0, height - 1, 0);
            require(roof.getX() == candidate.getX() && roof.getY() == 127 && roof.getZ() == candidate.getZ(),
                    "named roof position is candidate x, Y=127, candidate z");
            require(!roofState.is(Blocks.DIAMOND_BLOCK), "diamond marker differs from native roof state");
            started = server.getTickCount();

            if (PREPARE) prepare();
            else {
                boolean initiallyUnloaded = level.getChunkSource().getChunkNow(candidate.getX() >> 4, candidate.getZ() >> 4) == null;
                require(initiallyUnloaded, "candidate chunk is not loaded before startup backfill");
                require(LostEngineerHouse.wasPlaced(level, CELL_X, CELL_Z) == REPEAT,
                        REPEAT ? "regional claim survives the next server restart" : "cell is unclaimed before startup backfill");
            }
        } catch (Throwable error) { finish(error); }
    }

    private void prepare() {
        require(!LostEngineerHouse.wasPlaced(level, CELL_X, CELL_Z), "prepare starts with no placement claim");
        for (int x = origin.getX() >> 4; x <= (origin.getX() + 11) >> 4; x++)
            for (int z = origin.getZ() >> 4; z <= (origin.getZ() + 11) >> 4; z++) level.getChunk(x, z);
        require(level.getChunkSource().getChunkNow(candidate.getX() >> 4, candidate.getZ() >> 4) != null,
                "candidate and full house footprint generated in prepare phase");
        require(level.setBlock(roof, Blocks.DIAMOND_BLOCK.defaultBlockState(), 3), "write diamond roof sentinel");
        require(level.getBlockState(roof).is(Blocks.DIAMOND_BLOCK), "candidate roof sentinel saved in old chunk");
        require(!LostEngineerHouse.wasPlaced(level, CELL_X, CELL_Z), "prepare suppression keeps cell unclaimed");
        checks().add("PASS old candidate chunk prepared with diamond sentinel and no house claim");
        report.put("status", "PASS");
        writeReport();
        done = true;
    }

    private void tick(MinecraftServer server) {
        if (done || level == null) return;
        if (PREPARE) return;
        try {
            if (LostEngineerHouse.wasPlaced(level, CELL_X, CELL_Z)) {
                if (!verificationChunksLoaded) {
                    boolean unloaded = level.getChunkSource().getChunkNow(candidate.getX() >> 4, candidate.getZ() >> 4) == null;
                    require(unloaded == REPEAT, REPEAT ? "backfill skips loading an already claimed region"
                            : "scanner loaded candidate chunk only after selecting its saved region header slot");
                    for (int x = origin.getX() >> 4; x <= (origin.getX() + 11) >> 4; x++)
                        for (int z = origin.getZ() >> 4; z <= (origin.getZ() + 11) >> 4; z++) {
                            long packed=net.minecraft.world.level.ChunkPos.pack(x,z);
                            forced.put(packed,level.getForceLoadedChunks().contains(packed));
                            level.setChunkForced(x,z,true);level.getChunk(x,z);
                        }
                    verificationChunksLoaded = true;
                    claimObservedTick = server.getTickCount();
                    return;
                }
                if (server.getTickCount() - claimObservedTick < 20) return;
                require(level.getBlockState(roof).equals(roofState), "startup backfill replaced saved diamond with template roof");
                var engineers = level.getEntitiesOfClass(Villager.class,
                        new AABB(origin.getX(), origin.getY(), origin.getZ(), origin.getX() + 12, 128, origin.getZ() + 12),
                        LostEngineer::isEngineer);
                if(engineers.isEmpty() && server.getTickCount()-claimObservedTick<200)return;
                require(engineers.size() == 1, "exactly one restored lost engineer exists in the placed house: "+engineers.size());
                checks().add(REPEAT ? "PASS saved regional house and engineer remain single after restart and chunk reload"
                        : "PASS automatic old-region scan placed house without a player/candidate visit");
                report.put("status", "PASS");
                writeReport();
                done = true;
            } else if (server.getTickCount() - started > 600) {
                throw new IllegalStateException("startup backfill did not claim the existing candidate within 600 ticks");
            }
        } catch (Throwable error) { finish(error); }
    }

    private List<String> checks() {
        @SuppressWarnings("unchecked") List<String> values = (List<String>) report.computeIfAbsent("checks", ignored -> new ArrayList<String>());
        return values;
    }

    private void require(boolean valid, String check) {
        checks().add((valid ? "PASS " : "FAIL ") + check);
        if (!valid) throw new IllegalStateException(check);
    }

    private void finish(Throwable error) {
        if (done) return;
        report.put("status", "FAIL");
        report.put("error", error.toString());
        writeReport();
        done = true;
    }

    private void writeReport() {
        if(level!=null)for(var entry:forced.entrySet())if(!entry.getValue())level.setChunkForced(
                net.minecraft.world.level.ChunkPos.getX(entry.getKey()),net.minecraft.world.level.ChunkPos.getZ(entry.getKey()),false);
        try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
        catch (Exception error) { throw new RuntimeException(error); }
        System.out.println("LOST_ENGINEER_HOUSE_BACKFILL " + new GsonBuilder().create().toJson(report));
    }
}
