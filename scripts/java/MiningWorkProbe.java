package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Temporary native integration fixture; no player commands or translations. */
public final class MiningWorkProbe implements ModInitializer {
    private static final BlockPos CORE = new BlockPos(-600, 300, 485);
    private static final BlockPos TARGET = CORE.offset(-3, -1, -3);
    private final List<String> checks = new ArrayList<>();
    private final LinkedHashMap<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private ServerLevel level;
    private MechanismMiner.State miner;
    private boolean forcedBefore, initialized, done;
    private int waits, workTicks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            var chunk = new ChunkPos(CORE.getX() >> 4, CORE.getZ() >> 4);
            forcedBefore = level.getForceLoadedChunks().contains(chunk.pack());
            if (!forcedBefore) level.setChunkForced(chunk.x(), chunk.z(), true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (level == null || done) return;
            try { tick(); } catch (Throwable error) { finish(error); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (level != null && !done) finish(new IllegalStateException("server stopped before mining fixture completed"));
        });
    }

    private void tick() throws Exception {
        if (++waits > 400) throw new AssertionError("fixture timeout");
        var chunk = level.getChunkSource().getChunkNow(CORE.getX() >> 4, CORE.getZ() >> 4);
        if (chunk == null) return;
        if (!initialized) {
            for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
                BlockPos pos = CORE.offset(x, -1, z);
                if (!level.getBlockState(pos).isAir()) throw new IllegalStateException("fixture occupied: " + pos);
            }
            for (BlockPos pos : List.of(CORE, TARGET)) {
                if (!level.getBlockState(pos).isAir()) throw new IllegalStateException("fixture occupied: " + pos);
                originals.put(pos, level.getBlockState(pos));
            }
            level.setBlock(CORE, Content.MINER_CORE.defaultBlockState(), 3);
            level.setBlock(TARGET, Blocks.STONE.defaultBlockState(), 3);
            miner = new MechanismMiner.State();
            initialized = true;
        }
        boolean worked = MechanismMiner.work(level, CORE, miner, List.of());
        require(worked, "productive diamond-tool tick " + (workTicks + 1));
        workTicks++;
        require(!MechanismMiner.work(level, CORE, miner, List.of()), "duplicate work in same tick is rejected");
        if (workTicks == 1) {
            require(level.getBlockState(TARGET).is(Blocks.STONE), "stone survives first work tick");
            var damage = MiningDamage.get(chunk, TARGET, Blocks.STONE.defaultBlockState());
            require(damage.damage > 0 && damage.damage < 1, "partial block damage is retained in its chunk");
            require(damage == MiningDamage.get(chunk, TARGET, Blocks.STONE.defaultBlockState()), "different workers share the same block progress");
            require(damage.tool.is(Items.DIAMOND_PICKAXE), "stone uses diamond pickaxe");
        }
        if (!level.getBlockState(TARGET).isAir()) return;
        require(workTicks == 6, "stone breaks after six diamond-pickaxe work ticks");
        int cobble = level.getEntitiesOfClass(ItemEntity.class, new AABB(CORE).inflate(2)).stream()
                .filter(e -> e.getItem().is(Items.COBBLESTONE)).mapToInt(e -> e.getItem().getCount()).sum();
        require(cobble == 1, "completed native break produces one cobblestone at the core");
        level.setBlock(TARGET, Blocks.OAK_LOG.defaultBlockState(), 3);
        var log = MiningDamage.get(chunk, TARGET, level.getBlockState(TARGET));
        require(log.damage == 0 && log.tool.is(Items.DIAMOND_AXE), "replacement clears damage and selects diamond axe");
        level.setBlock(TARGET, Blocks.DIRT.defaultBlockState(), 3);
        var dirt = MiningDamage.get(chunk, TARGET, level.getBlockState(TARGET));
        require(dirt.damage == 0 && dirt.tool.is(Items.DIAMOND_SHOVEL), "dirt selects diamond shovel");
        verifyCoreArea();
        finish(null);
    }

    private void verifyCoreArea() {
        BlockPos edgeCore = new BlockPos(-593, 300, 495);
        BlockPos heart = edgeCore.west();
        for (BlockPos pos : List.of(edgeCore, heart)) {
            if (!level.getBlockState(pos).isAir()) throw new IllegalStateException("core-area fixture occupied: " + pos);
            originals.put(pos, level.getBlockState(pos));
        }
        var network = CopperNetworks.get(level);
        long corner = ChunkPos.pack(-37, 31);
        boolean hadCorner = network.data.tickets.contains(corner);
        require(!hadCorner, "diagonal work chunk has no prior copper-network ticket");
        level.setBlock(edgeCore, Content.MINER_CORE.defaultBlockState(), 3);
        for (int i = 0; i < 8; i++) network.tick();
        require(!network.data.tickets.contains(corner), "unconnected mining core does not force its work area");
        level.setBlock(heart, Content.MECHANISM_HEART.defaultBlockState(), 3);
        for (int i = 0; i < 16; i++) network.tick();
        require(network.data.tickets.contains(corner), "heart-connected mining core loads the diagonal chunk in its 7x7 work area");
        level.setBlock(heart, Blocks.AIR.defaultBlockState(), 3);
        for (int i = 0; i < 16; i++) network.tick();
        require(!network.data.tickets.contains(corner), "removing the heart releases the extra work-area ticket");
        level.setBlock(edgeCore, Blocks.AIR.defaultBlockState(), 3);
    }

    private void require(boolean condition, String check) {
        if (!condition) throw new AssertionError(check);
        if (!checks.contains(check)) checks.add(check);
    }

    private void finish(Throwable error) {
        if (done) return;
        done = true;
        try {
            for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (initialized) for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, new AABB(CORE).inflate(2))) item.discard();
            if (!forcedBefore) level.setChunkForced(CORE.getX() >> 4, CORE.getZ() >> 4, false);
            var report = new LinkedHashMap<String, Object>();
            report.put("status", error == null ? "PASS" : "FAIL");
            report.put("checks", checks);
            report.put("work_ticks", workTicks);
            if (error != null) { report.put("error", error.toString()); error.printStackTrace(); }
            Files.writeString(Path.of("../.tools/mining-work-result.json"), new Gson().toJson(report));
            System.out.println("GV2_MINING_WORK " + report.get("status"));
        } catch (Exception failure) { failure.printStackTrace(); }
    }
}
