package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native item ticks: mixed factory queues, repeated available space, and item expiry. */
public final class ConveyorFactoryQueueProbe implements ModInitializer {
    private static final BlockPos BELT = new BlockPos(40, 280, 8);
    private static final Direction[] DIRECTIONS = {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH};
    private final Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
    private final List<ItemEntity> items = new ArrayList<>();
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private ServerLevel level;
    private Container factory;
    private Direction direction;
    private boolean forced, ready, done;
    private int phase, ticks, removedInputs;
    private ItemEntity front, rear;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            forced = level.getForceLoadedChunks().contains(ChunkPos.pack(2, 0));
            if (!forced) level.setChunkForced(2, 0, true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || level.getChunkSource().getChunkNow(2, 0) == null) return;
            try {
                if (!ready) { ready = true; begin(); }
                else tick();
                if (!done) {
                    var upstream = BELT.relative(direction.getOpposite());
                    if (phase >= 10 && phase % 2 == 0) Conveyors.work(level, upstream, level.getBlockState(upstream));
                    Conveyors.work(level, BELT, level.getBlockState(BELT));
                    if (phase >= 10 && phase % 2 != 0) Conveyors.work(level, upstream, level.getBlockState(upstream));
                }
            } catch (Throwable error) { error.printStackTrace(); finish(error); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("stopped before factory queue probe completed"));
        });
    }

    private void begin() {
        clean(); ticks = removedInputs = 0;
        direction = phase < 8 ? DIRECTIONS[phase % 4] : phase >= 10 ? DIRECTIONS[phase - 10] : Direction.EAST;
        set(BELT, Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING, direction));
        BlockPos target = BELT.relative(direction);
        if (phase >= 4 && phase < 10) target = target.above();
        if (phase == 9) {
            set(target, Blocks.STONE.defaultBlockState());
            front = spawn(new ItemStack(Items.REDSTONE), .3, 5998);
            rear = spawn(new ItemStack(Items.EMERALD), -.3, -1);
            rear.setUnlimitedLifetime();
            check(front.getAge() == 5998, "expiry fixture uses the native age field");
            return;
        }
        set(target, Content.STEEL_FURNACE.defaultBlockState());
        factory = (Container) level.getBlockEntity(target);
        if (phase < 8) {
            boolean coalInFront = phase % 2 == 0;
            factory.setItem(coalInFront ? 0 : 1, new ItemStack(coalInFront ? Items.COAL : Items.IRON_INGOT, 64));
            front = spawn(new ItemStack(coalInFront ? Items.COAL : Items.IRON_INGOT, 64), .35, -1);
            rear = spawn(new ItemStack(coalInFront ? Items.IRON_INGOT : Items.COAL, 64), -.25, -1);
        } else if (phase >= 10) {
            var upstream = BELT.relative(direction.getOpposite());
            set(upstream, level.getBlockState(BELT));
            factory.setItem(0, new ItemStack(Items.COAL, 64));
            front = spawn(new ItemStack(Items.COAL, 64), 0, -1);
            rear = spawn(new ItemStack(Items.IRON_INGOT, 64), -1, -1);
            Conveyors.markResident(rear, upstream, level.getGameTime());
        } else {
            factory.setItem(0, new ItemStack(Items.COAL, 64));
            factory.setItem(1, new ItemStack(Items.IRON_INGOT, 64));
            for (int i = 0; i < 12; i++)
                spawn(new ItemStack(i % 2 == 0 ? Items.COAL : Items.IRON_INGOT, 64), .35 - i * .04, -1);
        }
    }

    private void tick() {
        ++ticks;
        if (phase < 8 && ticks >= 6) {
            int targetSlot = phase % 2 == 0 ? 1 : 0;
            check(factory.getItem(targetSlot).getCount() == 64 && rear.isRemoved(),
                    "phase " + phase + " " + direction + ": a full front ingredient never starves the other factory slot");
            check(front.isAlive() && front.getItem().getCount() == 64 && total() == 192,
                    "phase " + phase + ": blocked input and factory contents conserved exactly");
            next();
        } else if (phase == 8) {
            if (ticks == 5 || ticks == 10 || ticks == 15) {
                check(factory.getItem(0).getCount() == 64 && factory.getItem(1).getCount() == 64,
                        "crowded queue keeps both inputs full before consumption at tick " + ticks);
                factory.removeItem(0, 2); factory.removeItem(1, 1); removedInputs += 3;
            }
            if (ticks == 6 || ticks == 11 || ticks == 16)
                check(factory.getItem(0).getCount() == 64 && factory.getItem(1).getCount() == 64,
                        "old queued entities refill both freed input slots without being rethrown at tick " + ticks);
            if (ticks >= 20) {
                check(total() + removedInputs == 896, "twelve queued stacks survive repeated refills without loss or duplication");
                next();
            }
        } else if (phase == 9 && ticks >= 5) {
            check(front.isRemoved(), "ordinary items expire on a conveyor at the native lifetime limit");
            check(rear.isAlive() && rear.getAge() == -32768, "conveyors preserve explicitly unlimited native items");
            next();
        } else if (phase >= 10 && ticks >= 8) {
            check(factory.getItem(1).getCount() == 64 && rear.isRemoved(),
                    direction + ": queued iron arrives from the previous conveyor past a waiting coal stack");
            check(front.isAlive() && total() == 192,
                    direction + ": neighboring conveyor handoff conserves all factory and queued contents");
            if (phase == 13) finish(null); else next();
        }
    }

    private int total() {
        int total = items.stream().filter(item -> !item.isRemoved()).mapToInt(item -> item.getItem().getCount()).sum();
        if (factory != null) for (int slot = 0; slot < factory.getContainerSize(); slot++) total += factory.getItem(slot).getCount();
        return total;
    }
    private void next() { phase++; begin(); }
    private ItemEntity spawn(ItemStack stack, double along, int age) {
        var item = new ItemEntity(level, BELT.getX() + .5 + direction.getStepX() * along,
                BELT.getY() + 1.01, BELT.getZ() + .5 + direction.getStepZ() * along, stack);
        item.setNoGravity(true); item.setDeltaMovement(Vec3.ZERO);
        if (age >= 0) {
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            item.saveWithoutId(output);
            var tag = output.buildResult(); tag.putShort("Age", (short) age);
            item.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        }
        if (!level.addFreshEntity(item)) throw new AssertionError("item add failed");
        Conveyors.markResident(item, BELT, level.getGameTime());
        items.add(item); return item;
    }
    private void set(BlockPos pos, BlockState state) {
        if (!saved.containsKey(pos)) {
            var old = level.getBlockState(pos);
            if (!old.isAir() || level.getBlockEntity(pos) != null) throw new AssertionError("occupied fixture: " + pos);
            saved.put(pos, old);
        }
        level.setBlock(pos, state, 3);
    }
    private void clean() {
        items.forEach(ItemEntity::discard); items.clear();
        if (factory != null) factory.clearContent(); factory = null;
        saved.forEach((pos, state) -> level.setBlock(pos, state, 3)); saved.clear();
    }
    private void check(boolean passed, String message) { (passed ? checks : failures).add(message); }
    private void finish(Throwable failure) {
        if (done) return; done = true;
        if (failure != null) failures.add(failure.toString());
        if (level != null) { clean(); if (!forced) level.setChunkForced(2, 0, false); }
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("status", failures.isEmpty() ? "PASS" : "FAIL", "checks", checks, "failures", failures)) + "\n");
        } catch (Exception error) { throw new RuntimeException(error); }
    }
}
