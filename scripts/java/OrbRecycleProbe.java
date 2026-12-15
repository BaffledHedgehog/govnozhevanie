package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import dev.govnoshevanie2.probe.mixin.OrbRecycleDispenserAccess;
import dev.govnoshevanie2.probe.mixin.OrbRecycleHopperAccess;
import dev.govnoshevanie2.probe.mixin.OrbRecycleProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Console-only native hopper, dispenser and item-age conservation regression. */
public final class OrbRecycleProbe implements ModInitializer {
    private static final BlockPos HOPPER = new BlockPos(40, 280, 8);
    private static final BlockPos DISPENSER = HOPPER.east();
    private static final BlockPos LOCK = HOPPER.below();
    private static final BlockPos SLAB = HOPPER.above();
    private static final AABB AREA = new AABB(36, 276, 3, 46, 286, 14);
    private static final int CYCLES = 8, TICKS_PER_CYCLE = 800, BALLS = 8;
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<ItemEntity> owned = new ArrayList<>();
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private ServerLevel level;
    private boolean forced, placed, done;
    private int serverTicks, cycle;
    private long simulatedItemTicks;
    private int minimumObservedAge = Integer.MAX_VALUE;
    private int maximumEmittedAge = Integer.MIN_VALUE;
    private int emitted;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            long chunk = ChunkPos.pack(HOPPER.getX() >> 4, HOPPER.getZ() >> 4);
            forced = level.getForceLoadedChunks().contains(chunk);
            if (!forced) level.setChunkForced(HOPPER.getX() >> 4, HOPPER.getZ() >> 4, true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || ++serverTicks < 20) return;
            try {
                if (!placed) { setup(); runCycle(); return; }
                if (cycle < CYCLES) runCycle();
                if (cycle == CYCLES) finish(null);
            } catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("server stopped before orb recycle probe completed"));
        });
    }

    private void setup() {
        for (BlockPos pos : List.of(HOPPER, DISPENSER, LOCK, SLAB)) {
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new AssertionError("occupied probe fixture at " + pos);
            originals.put(pos, level.getBlockState(pos));
        }
        purgeKnownFixtureItems();
        if (!level.getEntitiesOfClass(ItemEntity.class, AREA).isEmpty())
            throw new AssertionError("item entities already occupy probe fixture area");
        placed = true;
        level.setBlock(HOPPER, Blocks.HOPPER.defaultBlockState()
                .setValue(HopperBlock.FACING, Direction.EAST).setValue(HopperBlock.ENABLED, false), 3);
        level.setBlock(LOCK, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        level.setBlock(DISPENSER, Blocks.DISPENSER.defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.NORTH), 3);
        level.setBlock(SLAB, Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM)
                .setValue(BlockStateProperties.WATERLOGGED, true), 3);
        var hopper = hopper();
        for (int i = 0; i < BALLS; i++) {
            ItemEntity item = new ItemEntity(level, HOPPER.getX() + .5, itemY(),
                    HOPPER.getZ() + .5, new ItemStack(Content.OBSCENE_BALL));
            item.setNoGravity(true);
            item.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(item);
            owned.add(item);
        }
        var live = liveBalls();
        if (live.size() != BALLS || ballCount(live) != BALLS)
            throw new AssertionError("starting ball entities were not added exactly");
        mergeAllBalls();
        live = liveBalls();
        ItemEntity merged = live.getFirst();
        require(merged.getItem().getCount() == BALLS && liveBalls().size() == 1,
                "native ItemEntity merge consolidates all starting balls without losing count");
        if (level.getBlockState(HOPPER).getValue(HopperBlock.ENABLED))
            throw new AssertionError("redstone block did not disable hopper");
        resetCooldown(hopper);
        HopperBlockEntity.pushItemsTick(level, HOPPER, level.getBlockState(HOPPER), hopper);
        require(!merged.isRemoved() && count(hopper) == 0,
                "redstone-disabled hopper does not suck a stationary item from the waterlogged slab");
        setLocked(false);
        if (!level.getBlockState(HOPPER).getValue(HopperBlock.ENABLED))
            throw new AssertionError("removing redstone lock did not enable hopper");
        resetCooldown(hopper);
        HopperBlockEntity.pushItemsTick(level, HOPPER, level.getBlockState(HOPPER), hopper);
        require(merged.isRemoved() && count(hopper()) == BALLS,
                "native hopper intake collects the merged ball stack exactly once");
    }

    private void runCycle() {
        var hopper = hopper();
        var dispenser = dispenser();
        if (count(hopper) != BALLS || !dispenser.isEmpty())
            throw new AssertionError("cycle " + cycle + " starts with incorrect inventories");
        for (int transfer = 0; transfer < BALLS && !hopper.isEmpty(); transfer++) {
            resetCooldown(hopper);
            HopperBlockEntity.pushItemsTick(level, HOPPER, level.getBlockState(HOPPER), hopper);
        }
        require(hopper.isEmpty() && count(dispenser) == BALLS,
                "ordinary native hopper transfers the full stack in bounded one-item attempts");

        var state = level.getBlockState(DISPENSER);
        var nativeDispenser = (OrbRecycleDispenserAccess) (Object) Blocks.DISPENSER;
        while (!dispenser.isEmpty()) nativeDispenser.gv2$dispenseFrom(level, state, DISPENSER);
        require(dispenser.isEmpty(), "native default dispenser emits the complete container stack");
        var emittedBalls = liveBalls();
        for (ItemEntity item : emittedBalls) if (!owned.contains(item)) owned.add(item);
        require(emittedBalls.size() == BALLS, "dispenser creates one live item entity per ball");
        require(emittedBalls.stream().allMatch(item -> item.getAge() == 0),
                "native dispenser creates replacement item entities at age zero");
        emitted += emittedBalls.size();
        for (ItemEntity item : emittedBalls) {
            maximumEmittedAge = Math.max(maximumEmittedAge, item.getAge());
            item.setNoGravity(true);
            item.setDeltaMovement(Vec3.ZERO);
            item.setPos(HOPPER.getX() + .5, itemY(), HOPPER.getZ() + .5);
        }
        mergeAllBalls();
        var mergedBalls = liveBalls();
        if (mergedBalls.size() != 1 || ballCount(mergedBalls) != BALLS)
            throw new AssertionError("native merge did not preserve the dispensed ball stack");
        ItemEntity merged = mergedBalls.getFirst();
        require(merged.getItem().getCount() == BALLS && liveBalls().size() == 1,
                "native merge after dispensing preserves the full multi-ball count");

        for (int tick = 0; tick < TICKS_PER_CYCLE; tick++) {
            if (!merged.isAlive()) throw new AssertionError("ball stack removed before hopper return");
            level.tickNonPassenger(merged);
            simulatedItemTicks++;
            // This isolates item aging and recycling, not the chamber's random bounce.
            // Water buoyancy still accelerates a no-gravity item; keep the age fixture
            // over its own hopper instead of letting it drift out of the reserved area.
            merged.setPos(HOPPER.getX() + .5, itemY(), HOPPER.getZ() + .5);
            merged.setDeltaMovement(Vec3.ZERO);
        }
        minimumObservedAge = Math.min(minimumObservedAge, merged.getAge());
        require(merged.getAge() < 5_999, "each simulated cycle remains below the five-minute expiry age");
        setLocked(true);
        if (level.getBlockState(HOPPER).getValue(HopperBlock.ENABLED))
            throw new AssertionError("redstone block did not relock hopper");
        resetCooldown(hopper);
        HopperBlockEntity.pushItemsTick(level, HOPPER, level.getBlockState(HOPPER), hopper);
        require(!merged.isRemoved() && count(hopper) == 0,
                "redstone-locked hopper leaves the returned stack on the waterlogged slab");
        setLocked(false);
        if (!level.getBlockState(HOPPER).getValue(HopperBlock.ENABLED))
            throw new AssertionError("removing redstone lock did not enable hopper");
        resetCooldown(hopper);
        HopperBlockEntity.pushItemsTick(level, HOPPER, level.getBlockState(HOPPER), hopper);
        require(merged.isRemoved() && count(hopper) == BALLS && liveBalls().isEmpty(),
                "native hopper recollection preserves exact count and removes the emitted entity");

        for (int slot = 0; slot < dispenser.getContainerSize(); slot++) dispenser.setItem(slot, ItemStack.EMPTY);
        cycle++;
    }

    private List<ItemEntity> liveBalls() {
        return level.getEntitiesOfClass(ItemEntity.class, AREA,
                item -> item.isAlive() && item.getItem().is(Content.OBSCENE_BALL));
    }
    private void mergeAllBalls() {
        for (int merge = 0; merge < BALLS - 1; merge++) {
            var live = liveBalls();
            if (live.size() <= 1) break;
            int before = live.size();
            ((OrbRecycleProbeAccess) live.getFirst()).gv2$tryMerge(live.get(1));
            var after = liveBalls();
            if (after.size() != before - 1 || ballCount(after) != BALLS)
                throw new AssertionError("native merge did not retain the full stack after merge " + merge);
        }
        var merged = liveBalls();
        if (merged.size() != 1 || ballCount(merged) != BALLS)
            throw new AssertionError("native merge did not consolidate exactly " + BALLS + " balls");
    }
    private static int ballCount(List<ItemEntity> entities) {
        return entities.stream().mapToInt(entity -> entity.getItem().getCount()).sum();
    }
    private static boolean isKnownFixtureItem(ItemStack stack) {
        return stack.is(Content.OBSCENE_BALL) || stack.is(Content.DRILLING_SUSPENSION)
                || stack.is(net.minecraft.world.item.Items.HOPPER)
                || stack.is(net.minecraft.world.item.Items.OAK_SLAB)
                || stack.is(net.minecraft.world.item.Items.DISPENSER)
                || stack.is(net.minecraft.world.item.Items.REDSTONE_BLOCK);
    }
    private void purgeKnownFixtureItems() {
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, AREA))
            if (isKnownFixtureItem(item.getItem())) item.discard();
    }
    private double itemY() { return SLAB.getY() + .5; }
    private void setLocked(boolean locked) {
        level.setBlock(LOCK, locked ? Blocks.REDSTONE_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
    }
    private static void resetCooldown(HopperBlockEntity hopper) {
        ((OrbRecycleHopperAccess) hopper).gv2$setCooldown(0);
    }
    private HopperBlockEntity hopper() { return (HopperBlockEntity) level.getBlockEntity(HOPPER); }
    private DispenserBlockEntity dispenser() { return (DispenserBlockEntity) level.getBlockEntity(DISPENSER); }
    private static int count(Container container) {
        int count = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++)
            if (container.getItem(slot).is(Content.OBSCENE_BALL)) count += container.getItem(slot).getCount();
        return count;
    }
    private void require(boolean passed, String label) {
        if (passed) checks.add(label); else failures.add(label);
    }
    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        if (failure != null) failures.add(failure.toString());
        try {
            if (level != null) {
                for (BlockPos pos : List.of(HOPPER, DISPENSER))
                    if (level.getBlockEntity(pos) instanceof Container container) container.clearContent();
            }
            if (placed && level != null) for (var entry : originals.entrySet())
                level.setBlock(entry.getKey(), entry.getValue(), 3);
            for (ItemEntity item : owned) item.discard();
            if (level != null) purgeKnownFixtureItems();
            if (level != null && !forced) level.setChunkForced(HOPPER.getX() >> 4, HOPPER.getZ() >> 4, false);
            var report = new LinkedHashMap<String, Object>();
            report.put("status", failure == null && failures.isEmpty() ? "PASS" : "FAIL");
            report.put("checks", checks);
            report.put("failures", failures);
            report.put("cycles", cycle);
            report.put("balls", BALLS);
            report.put("simulated_item_ticks", simulatedItemTicks);
            report.put("ticks_per_cycle", TICKS_PER_CYCLE);
            report.put("emitted_entities", emitted);
            report.put("minimum_observed_age", minimumObservedAge);
            report.put("maximum_emitted_age", maximumEmittedAge);
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
        } catch (Exception problem) { throw new RuntimeException(problem); }
    }
}
