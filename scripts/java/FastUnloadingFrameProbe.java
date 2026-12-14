package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.AABB;

import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** Small native-world cadence and recipe regression probe. */
public final class FastUnloadingFrameProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<ItemFrame> frames = new ArrayList<>();
    private final List<ItemEntity> drops = new ArrayList<>();
    private ServerLevel level;
    private boolean finished;
    private int ticks;
    private boolean wasForced;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> { level = server.overworld(); wasForced=level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0)); level.setChunkForced(0,0,true);level.getChunk(0,0); });
        ServerTickEvents.END_SERVER_TICK.register(this::run);
    }

    private void run(MinecraftServer server) {
        if (finished || level == null || ++ticks < 80) return;
        Throwable failure = null; BlockPos pos = null; Container chest = null;
        long oldTime = level.getGameTime(); net.minecraft.world.level.block.state.BlockState oldBlock = null;
        try {
            checkRecipe(); pos = findAirFixture(); oldBlock = level.getBlockState(pos);
            level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 3); chest = MachineInventory.containerAt(level, pos);
            require(chest != null && chest.getContainerSize() >= 3, "loaded fixture chest is available");
            oneFrameThreeTicks(pos, chest); sharedFrames(pos, chest);
            slowFrameCadence(pos, chest); occupiedConveyor(pos, chest); mixedFrames(pos, chest);
        } catch (Throwable error) { failure = error; error.printStackTrace(); }
        finally {
            finished = true;
            try {
                ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(oldTime);
                if (chest != null) { chest.clearContent(); chest.setChanged(); }
                frames.forEach(ItemFrame::discard); drops.forEach(ItemEntity::discard);
                if (pos != null && oldBlock != null) level.setBlock(pos, oldBlock, 18);
            } catch (Throwable cleanup) { cleanup.printStackTrace(); if (failure == null) failure = cleanup; }
            report(failure);
            if (!wasForced) level.setChunkForced(0,0,false);
        }
    }

    private void checkRecipe() {
        var key = ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE, Govnoshevanie2.id("unloading_frame"));
        var recipe = (net.minecraft.world.item.crafting.CraftingRecipe) level.recipeAccess().byKey(key).orElseThrow().value();
        var valid = CraftingInput.of(2, 1, List.of(new ItemStack(Content.HOPPER_ENHANCER), new ItemStack(Items.ITEM_FRAME)));
        var raw = CraftingInput.of(2, 1, List.of(new ItemStack(Items.HOPPER), new ItemStack(Items.ITEM_FRAME)));
        require(recipe.matches(valid, level) && recipe.assemble(valid).is(Content.UNLOADING_FRAME), "native recipe assembles from enhancer and frame");
        require(!recipe.matches(raw, level), "raw hopper is rejected by recipe and crafter assembler");
        var slowKey = ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE, Govnoshevanie2.id("slow_unloading_frame"));
        var slow = (net.minecraft.world.item.crafting.CraftingRecipe) level.recipeAccess().byKey(slowKey).orElseThrow().value();
        require(slow.matches(raw, level) && slow.assemble(raw).is(Content.SLOW_UNLOADING_FRAME),
                "slow frame native recipe uses an ordinary hopper and frame");
        require(!slow.matches(valid, level), "slow frame recipe does not overlap the fast frame recipe");
    }

    private BlockPos findAirFixture() {
        BlockPos spawn = new BlockPos(10,250,10);
        for (int dy = -1; dy <= 2; dy++) for (int dx = -2; dx < 2; dx++) for (int dz = -2; dz < 2; dz++) {
            BlockPos pos = spawn.offset(dx, dy, dz);
            if (air(pos) && air(pos.relative(Direction.NORTH)) && air(pos.relative(Direction.SOUTH))) return pos;
        }
        throw new AssertionError("no north/south AIR fixture in loaded 4x4 spawn area");
    }
    private boolean air(BlockPos pos) { return level.isInWorldBounds(pos)
            && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null && level.getBlockState(pos).isAir(); }

    private void oneFrameThreeTicks(BlockPos pos, Container source) {
        ItemFrame frame = fixtureFrame(pos, Direction.NORTH);
        for (int slot = 0; slot < 3; slot++) source.setItem(slot, new ItemStack(Items.DIRT, 64));
        long start = level.getGameTime();
        try {
            UnloadingFrames.mark(frame);
            for (int age = 1; age <= 3; age++) {
                ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start + age); tick(frame, pos);
                require(stored(source) == 192 - age * 64, "one 64-item stack removed at t+" + age);
                if (age == 1) {
                    tick(frame, pos);
                    require(stored(source) == 128 && countDrops(pos) == 64, "same-time second tick does not unload twice");
                }
            }
            require(countDrops(pos) == 192, "three consecutive ticks conserve 192 items");
        } finally {
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start); source.clearContent(); source.setChanged(); frame.discard(); clearDrops();
        }
    }

    private void sharedFrames(BlockPos pos, Container source) {
        ItemFrame north = fixtureFrame(pos, Direction.NORTH), south = fixtureFrame(pos, Direction.SOUTH);
        long start = level.getGameTime();
        try {
            source.setItem(0, new ItemStack(Items.DIRT, 64)); UnloadingFrames.mark(north); UnloadingFrames.mark(south);
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start + 1); tick(north, pos); tick(south, pos);
            require(stored(source) == 0 && frameDrops(north) == 32 && frameDrops(south) == 32, "shared frames split one 64 stack 32+32 per tick");
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start + 2); source.setItem(0, new ItemStack(Items.DIRT, 5));
            int nb = frameDrops(north), sb = frameDrops(south); tick(north, pos);
            int oddN = frameDrops(north) - nb, oddS = frameDrops(south) - sb;
            require(oddN + oddS == 5 && Math.abs(oddN - oddS) == 1, "odd stack remainder splits 3+2");
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start + 3); source.setItem(0, new ItemStack(Items.DIRT));
            nb = frameDrops(north); sb = frameDrops(south); tick(north, pos);
            int singleN = frameDrops(north) - nb, singleS = frameDrops(south) - sb;
            require(singleN + singleS == 1 && (singleN == 1) != (oddN == 3), "single-item destination rotates after odd remainder");
        } finally {
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start); source.clearContent(); source.setChanged(); north.discard(); south.discard();
        }
    }

    private void slowFrameCadence(BlockPos pos, Container source) {
        ItemFrame frame = fixtureFrame(pos, Direction.NORTH);
        long start = level.getGameTime();
        try {
            clearDrops(); source.clearContent(); source.setItem(0, new ItemStack(Items.DIRT, 64));
            UnloadingFrames.mark(frame, true);
            require(UnloadingFrames.isSlow(frame) && frame.getPickResult().is(Content.SLOW_UNLOADING_FRAME),
                    "slow frame retains its native drop variant");
            for (int age = 1; age <= 3; age++) {
                ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start + age);
                tick(frame, pos); tick(frame, pos);
                require(stored(source) == 64 - age && countDrops(pos) == age,
                        "slow frame unloads exactly one item at t+" + age + " without duplicate same-tick extraction");
            }
        } finally {
            frame.discard(); clearDrops(); source.clearContent(); source.setChanged();
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start);
        }
    }

    private void occupiedConveyor(BlockPos pos, Container source) {
        ItemFrame frame = fixtureFrame(pos, Direction.NORTH);
        BlockPos belt = frame.getPos().below(2);
        var old = level.getBlockState(belt);
        long start = level.getGameTime(); ItemEntity resident = null;
        try {
            require(old.isAir(), "slow frame conveyor fixture is empty");
            level.setBlock(belt, Content.MECHANICAL_CONVEYOR.defaultBlockState(), 18);
            source.setItem(0, new ItemStack(Items.DIRT, 8)); UnloadingFrames.mark(frame, true);
            resident = new ItemEntity(level, belt.getX()+.5, belt.getY()+1.01, belt.getZ()+.5, new ItemStack(Items.COBBLESTONE));
            resident.setNoGravity(true); require(level.addFreshEntity(resident), "live conveyor resident spawned");
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start + 1);
            tick(frame, pos);
            require(stored(source)==8 && countDrops(pos)==0, "one live item on conveyor blocks slow frame output");
            resident.discard();
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start + 2);
            tick(frame, pos);
            require(stored(source)==7 && countDrops(pos)==1, "slow frame immediately resumes after conveyor clears");
        } finally {
            if(resident!=null)resident.discard(); frame.discard(); clearDrops(); source.clearContent(); source.setChanged();
            level.setBlock(belt,old,18);
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start);
        }
    }

    private void mixedFrames(BlockPos pos, Container source) {
        ItemFrame fast=fixtureFrame(pos,Direction.NORTH), slow=fixtureFrame(pos,Direction.SOUTH);
        long start=level.getGameTime();
        try {
            clearDrops(); source.clearContent(); source.setItem(0,new ItemStack(Items.DIRT,64));
            source.setItem(1,new ItemStack(Items.DIRT,64));
            UnloadingFrames.mark(slow,true);
            for(int age=1;age<=4;age++) {
                int before=frameDrops(slow);
                ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start+age);
                tick(fast,pos);tick(slow,pos);
                require(frameDrops(slow)-before<=1,"fast batch never sends more than one item through slow recipient at t+"+age);
            }
            require(frameDrops(fast)>0 && frameDrops(slow)>0,"both fast and slow frames receive turns on one container");
            require(stored(source)+countDrops(pos)==128,"mixed frame speeds conserve all source items");
        } finally {
            fast.discard();slow.discard();clearDrops();source.clearContent();source.setChanged();
            ((net.minecraft.world.level.storage.ServerLevelData)level.getLevelData()).setGameTime(start);
        }
    }

    private ItemFrame fixtureFrame(BlockPos support, Direction face) {
        ItemFrame frame = new ItemFrame(level, support.relative(face), face); frames.add(frame);
        require(frame.survives() && level.addFreshEntity(frame), "native frame attaches on " + face); UnloadingFrames.mark(frame); return frame;
    }
    private Set<UUID> nearbyIds(BlockPos pos) { return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3)).stream().map(ItemEntity::getUUID).collect(Collectors.toSet()); }
    private void tick(ItemFrame frame, BlockPos pos) { var before = nearbyIds(pos); try { UnloadingFrames.tick(frame); } finally { capture(pos, before); } }
    private void capture(BlockPos pos, Set<UUID> before) { for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3))) if (!before.contains(e.getUUID()) && !drops.contains(e)) drops.add(e); }
    private void clearDrops() { drops.forEach(ItemEntity::discard); drops.clear(); }
    private int countDrops(BlockPos pos) { return drops.stream().filter(e -> e.isAlive() && e.getItem().is(Items.DIRT)).mapToInt(e -> e.getItem().getCount()).sum(); }
    private int frameDrops(ItemFrame frame) { var box = new AABB(frame.getPos()).inflate(.65); return drops.stream().filter(e -> e.isAlive() && box.intersects(e.getBoundingBox()) && e.getItem().is(Items.DIRT)).mapToInt(e -> e.getItem().getCount()).sum(); }
    private static int stored(Container c) { int n = 0; for (int i = 0; i < c.getContainerSize(); i++) n += c.getItem(i).getCount(); return n; }
    private void require(boolean ok, String label) { if (!ok) throw new AssertionError(label); checks.add(label); }
    private void report(Throwable error) {
        try { Path p = Path.of(System.getProperty("gv2.edgeReport", "unloading-frame-fast.json")); Files.createDirectories(p.toAbsolutePath().getParent());
            Files.writeString(p, new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status", error == null ? "PASS" : "FAIL", "checks", checks, "error", error == null ? "" : error.toString())));
        } catch (Exception e) { e.printStackTrace(); }
        System.out.println("GV2_FAST_UNLOADING_FRAME " + (error == null ? "PASS" : "FAIL") + " " + checks);
    }
}
