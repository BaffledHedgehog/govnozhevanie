package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import java.nio.file.*;
import java.util.*;

/** Native hopper ticks feed both typed factory inputs from every usable hopper direction. */
public final class SteelHopperProbe implements ModInitializer {
    private static final BlockPos FACTORY = new BlockPos(-632, 210, 552);
    private static final Direction[] FACES = {Direction.UP, Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH};
    private final Map<BlockPos, BlockState> original = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private ServerLevel level;
    private SteelFurnaceBlockEntity factory;
    private HopperBlockEntity hopper;
    private BlockPos hopperPos;
    private int age, stage, attempt;
    private boolean forced, done;

    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done && level != null) finish(server, new AssertionError("early stop")); });
    }
    private void tick(MinecraftServer server) {
        if (done) return;
        try {
            if (level == null) {
                level = server.overworld();
                int cx = FACTORY.getX() >> 4, cz = FACTORY.getZ() >> 4;
                forced = !level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(cx, cz));
                if (forced) level.setChunkForced(cx, cz, true);
                level.getChunk(cx, cz);
                for (Direction side : FACES) snapshot(FACTORY.relative(side));
                snapshot(FACTORY);
                level.setBlock(FACTORY, Content.STEEL_FURNACE.defaultBlockState(), 3);
                factory = (SteelFurnaceBlockEntity) level.getBlockEntity(FACTORY);
                require(HopperBlockEntity.getContainerAt(level, FACTORY) == factory, "native hopper discovers factory container");
                return;
            }
            if (++age > 1200) throw new AssertionError("hopper fixture timeout");
            if (stage == 0) {
                hopperPos = FACTORY.relative(FACES[attempt % FACES.length]);
                level.setBlock(hopperPos, Blocks.HOPPER.defaultBlockState()
                        .setValue(HopperBlock.FACING, FACES[attempt % FACES.length].getOpposite()), 3);
                hopper = (HopperBlockEntity) level.getBlockEntity(hopperPos);
                factory.clearContent();
                if (attempt >= FACES.length) HopperEnhancers.install(hopper);
                int count = attempt >= FACES.length ? 64 : 2;
                hopper.setItem(0, new ItemStack(Items.COAL, count));
                hopper.setItem(1, new ItemStack(Items.IRON_INGOT, count));
                hopper.setItem(2, new ItemStack(Items.DIRT));
                hopper.setChanged();
                stage = 1; age = 0;
            } else {
                int count = attempt >= FACES.length ? 64 : 2;
                if (factory.getItem(0).getCount() != count || factory.getItem(1).getCount() != count) {
                    if (age > 60) throw new AssertionError("factory input stalled: face="+FACES[attempt%5]+", enhanced="+(attempt>=5)+", coal="+factory.getItem(0)+", iron="+factory.getItem(1));
                    return;
                }
                require(factory.getItem(0).is(Items.COAL) && factory.getItem(1).is(Items.IRON_INGOT), "typed input slots: "+attempt);
                require(hopper.getItem(0).isEmpty() && hopper.getItem(1).isEmpty() && hopper.getItem(2).is(Items.DIRT), "accepted inputs transferred once; dirt retained: "+attempt);
                require(factory.progress() == 0, "unpowered factory retains inputs without processing: "+attempt);
                hopper.clearContent();
                level.setBlock(hopperPos, Blocks.AIR.defaultBlockState(), 3);
                // Removing a probe-owned enhanced hopper drops its upgrade. Keep
                // that drop out of the next hopper's native pickup inventory.
                for (var item : level.getEntitiesOfClass(ItemEntity.class, new AABB(FACTORY).inflate(3))) item.discard();
                if (++attempt == FACES.length * 2) finish(server, null);
                else stage = 0;
            }
        } catch (Throwable error) { error.printStackTrace(); finish(server, error); }
    }
    private void snapshot(BlockPos pos) {
        if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null) throw new AssertionError("occupied fixture cell: "+pos);
        original.put(pos, level.getBlockState(pos));
    }
    private void require(boolean passed, String label) { if (!passed) throw new AssertionError(label); checks.add(label); }
    private void finish(MinecraftServer server, Throwable error) {
        if (done) return;
        done = true;
        try {
            for (BlockPos pos : original.keySet()) if (level.getBlockEntity(pos) instanceof Container inventory) inventory.clearContent();
            for (var entry : original.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            for (var item : level.getEntitiesOfClass(ItemEntity.class, new AABB(FACTORY).inflate(3))) item.discard();
            if (forced) level.setChunkForced(FACTORY.getX() >> 4, FACTORY.getZ() >> 4, false);
            var report = new LinkedHashMap<String,Object>(); report.put("status", error == null ? "PASS" : "FAIL");
            report.put("checks", checks); if (error != null) report.put("error", error.toString());
            Files.writeString(Path.of(System.getProperty("gv2.beamWork")).resolve("steel-hoppers.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception failure) { failure.printStackTrace(); }
        server.halt(false);
    }
}
