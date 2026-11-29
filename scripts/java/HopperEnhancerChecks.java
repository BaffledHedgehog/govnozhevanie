package dev.govnoshevanie2;

import net.minecraft.advancements.triggers.InventoryChangeTrigger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Bounded dev-only checks for native hopper enhancer behavior. */
public final class HopperEnhancerChecks {
    private static final BlockPos INSTALL = new BlockPos(100, 90, 116);
    public static final BlockPos PIPE = new BlockPos(100, 90, 120);
    private static final BlockPos PUSH = new BlockPos(106, 90, 120);
    private static final BlockPos PARTIAL = new BlockPos(110, 90, 120);
    private static final BlockPos FULL = new BlockPos(114, 90, 120);
    private static final BlockPos PAUSE = new BlockPos(104, 90, 116);
    private static final BlockPos PULL = new BlockPos(118, 90, 120);
    private static final List<BlockPos> FIXTURE = List.of(
            INSTALL, PIPE, PIPE.above(), PIPE.relative(Direction.EAST),
            PUSH, PUSH.relative(Direction.EAST), PARTIAL, PARTIAL.relative(Direction.EAST),
            FULL, FULL.relative(Direction.EAST), PAUSE, PAUSE.above(), PAUSE.relative(Direction.EAST), PULL, PULL.above(),
            new BlockPos(104, 90, 120), new BlockPos(104, 90, 120).above(),
            new BlockPos(105, 90, 120));
    private static final LinkedHashMap<BlockPos, net.minecraft.world.level.block.state.BlockState> ORIGINALS = new LinkedHashMap<>();
    private static final ArrayList<ItemEntity> ITEMS = new ArrayList<>();
    private static final Set<UUID> PREEXISTING_ITEMS = new HashSet<>();
    private static ServerLevel currentLevel;
    private static long pipeStart;
    private static boolean active, pipeChecked;
    private static List<String> report;

    private HopperEnhancerChecks() {}

    public static void run(ServerLevel level, ServerPlayer actor, List<String> checks) throws Exception {
        if (active) throw new IllegalStateException("hopper enhancer fixture already active");
        currentLevel = level;
        report = checks;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, fixtureBounds())) PREEXISTING_ITEMS.add(item.getUUID());
        for (BlockPos pos : FIXTURE) {
            if (!level.hasChunkAt(pos)) throw new IllegalStateException("hopper fixture chunk is not loaded: " + pos);
            var state = level.getBlockState(pos);
            if (!state.isAir() || level.getBlockEntity(pos) != null)
                throw new IllegalStateException("hopper fixture position is occupied: " + pos + " = " + state);
            ORIGINALS.put(pos.immutable(), state);
        }
        active = true;
        recipeUnlock(level, actor, checks);
        install(level, actor, checks);
        pushChecks(level, checks);
        pullChecks(level, checks);
        preparePipe(level, checks);
        pipeStart = level.getGameTime();
    }

    /** Call once at END_SERVER_TICK until it returns true. */
    public static boolean tick(ServerLevel level) {
        if (!active || pipeChecked || level != currentLevel || level.getGameTime() - pipeStart < 5) return pipeChecked;
        pipeChecked = true;
        Container output = MachineInventory.containerAt(level, PIPE.relative(Direction.EAST));
        Container ordinaryOutput = MachineInventory.containerAt(level, new BlockPos(105, 90, 120));
        int accelerated = total(output, Items.DIAMOND);
        int ordinary = total(ordinaryOutput, Items.DIAMOND);
        add(accelerated == 256, "five native ticks transfer four full stacks through the enhanced hopper (actual " + accelerated + ")");
        add(ordinary <= 1, "ordinary hopper retains native 8-tick transfer cadence (output " + ordinary + ")");
        return true;
    }

    public static void cleanup(ServerLevel level) {
        if (!active || level != currentLevel) return;
        for (ItemEntity item : ITEMS) if (!item.isRemoved()) item.discard();
        for (BlockPos pos : FIXTURE) {
            var be = level.getBlockEntity(pos);
            if (be instanceof HopperBlockEntity hopper && HopperEnhancers.enhanced(hopper)) {
                // Normal block removal runs the production drop/visual cleanup hook.
                be.preRemoveSideEffects(pos, level.getBlockState(pos));
            }
            level.setBlock(pos, ORIGINALS.getOrDefault(pos, Blocks.AIR.defaultBlockState()), 3);
        }
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, fixtureBounds()))
            if (!PREEXISTING_ITEMS.contains(item.getUUID())) item.discard();
        ORIGINALS.clear(); ITEMS.clear(); PREEXISTING_ITEMS.clear(); active = false; pipeChecked = false; currentLevel = null; report = null;
    }

    private static void recipeUnlock(ServerLevel level, ServerPlayer actor, List<String> checks) {
        var id = ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id("hopper_enhancer"));
        var recipe = (net.minecraft.world.item.crafting.CraftingRecipe) level.recipeAccess().byKey(id).orElseThrow().value();
        var input = CraftingInput.of(3, 3, List.of(
                new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.REDSTONE_BLOCK), new ItemStack(Items.GOLD_INGOT),
                new ItemStack(Items.REDSTONE_BLOCK), new ItemStack(Items.HOPPER), new ItemStack(Items.REDSTONE_BLOCK),
                new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.REDSTONE_BLOCK), new ItemStack(Items.GOLD_INGOT)));
        add(recipe.matches(input, level) && recipe.assemble(input).is(Content.HOPPER_ENHANCER),
                "native shaped recipe uses the exact legacy hopper, gold and redstone layout");
        var advancement = level.getServer().getAdvancements().get(Govnoshevanie2.id("recipes/hopper_enhancer"));
        if (advancement == null) throw new IllegalStateException("hopper enhancer recipe advancement missing");
        var tracker = actor.getAdvancements();
        for (String criterion : advancement.value().criteria().keySet()) tracker.revoke(advancement, criterion);
        actor.getRecipeBook().removeRecipes(level.recipeAccess().byKey(id).stream().toList(), actor);
        var trigger = (InventoryChangeTrigger) net.minecraft.advancements.triggers.CriteriaTriggers.INVENTORY_CHANGED;
        for (var ingredient : List.of(Items.HOPPER, Items.GOLD_INGOT, Items.REDSTONE_BLOCK)) {
            actor.getInventory().clearContent();
            actor.getInventory().setItem(0, new ItemStack(ingredient));
            trigger.trigger(actor, actor.getInventory(), actor.getInventory().getItem(0));
            add(actor.getRecipeBook().contains(id), "native inventory_changed unlocks hopper enhancer from " + ingredient);
            for (String criterion : advancement.value().criteria().keySet()) tracker.revoke(advancement, criterion);
            actor.getRecipeBook().removeRecipes(level.recipeAccess().byKey(id).stream().toList(), actor);
        }
    }

    private static void install(ServerLevel level, ServerPlayer actor, List<String> checks) {
        put(level, INSTALL, Blocks.HOPPER.defaultBlockState());
        var hopper = hopper(level, INSTALL);
        actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Content.HOPPER_ENHANCER, 2));
        var hit = new BlockHitResult(Vec3.atCenterOf(INSTALL).relative(Direction.UP, .5), Direction.UP, INSTALL, false);
        var context = new UseOnContext(actor, InteractionHand.MAIN_HAND, hit);
        var first = Content.HOPPER_ENHANCER.useOn(context);
        add(first.consumesAction() && HopperEnhancers.enhanced(hopper)
                        && actor.getMainHandItem().getCount() == 1,
                "top-face installation consumes one and marks the hopper");
        var second = Content.HOPPER_ENHANCER.useOn(context);
        add(second.consumesAction() && actor.getMainHandItem().getCount() == 1,
                "second installation is consumed without consuming another enhancer");
    }

    private static void pushChecks(ServerLevel level, List<String> checks) {
        HopperBlockEntity hopper = setupHopper(level, PUSH, Direction.EAST, true);
        BarrelBlockEntity output = barrel(level, PUSH.relative(Direction.EAST));
        hopper.setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        HopperBlockEntity.pushItemsTick(level, PUSH, level.getBlockState(PUSH), hopper);
        add(total(output, Items.IRON_INGOT) == 64 && hopper.isEmpty(), "native enhanced hopper pushes the whole stack");

        hopper = setupHopper(level, PARTIAL, Direction.EAST, true);
        output = barrel(level, PARTIAL.relative(Direction.EAST));
        for (int i = 0; i < output.getContainerSize(); i++) output.setItem(i, new ItemStack(Items.DIRT, 64));
        output.setItem(output.getContainerSize() - 1, new ItemStack(Items.IRON_INGOT, 60));
        hopper.setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        HopperBlockEntity.pushItemsTick(level, PARTIAL, level.getBlockState(PARTIAL), hopper);
        add(total(output, Items.IRON_INGOT) + count(hopper, Items.IRON_INGOT) == 124
                        && count(hopper, Items.IRON_INGOT) == 60,
                "partial output preserves every item across source and destination");

        hopper = setupHopper(level, FULL, Direction.EAST, true);
        output = barrel(level, FULL.relative(Direction.EAST));
        for (int i = 0; i < output.getContainerSize(); i++) output.setItem(i, new ItemStack(Items.DIRT, 64));
        hopper.setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        HopperBlockEntity.pushItemsTick(level, FULL, level.getBlockState(FULL), hopper);
        add(count(hopper, Items.IRON_INGOT) == 64 && total(output, Items.IRON_INGOT) == 0,
                "full output leaves source stack untouched");
        HopperBlockEntity paused = setupHopper(level, PAUSE, Direction.EAST, true);
        BarrelBlockEntity pausedOutput = barrel(level, PAUSE.relative(Direction.EAST));
        for (int i = 0; i < pausedOutput.getContainerSize(); i++) pausedOutput.setItem(i, new ItemStack(Items.DIRT, 64));
        pausedOutput.setItem(pausedOutput.getContainerSize() - 1, new ItemStack(Items.IRON_INGOT, 60));
        paused.setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        put(level, PAUSE.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        HopperBlockEntity.pushItemsTick(level, PAUSE, level.getBlockState(PAUSE), paused);
        add(count(paused, Items.IRON_INGOT) == 64 && count(pausedOutput, Items.IRON_INGOT) == 60,
                "redstone-disabled enhanced hopper pauses a transfer that has room");
    }

    private static void pullChecks(ServerLevel level, List<String> checks) {
        put(level, PULL.above(), Blocks.FURNACE.defaultBlockState());
        HopperBlockEntity hopper = setupHopper(level, PULL, Direction.EAST, true);
        FurnaceBlockEntity furnace = (FurnaceBlockEntity) level.getBlockEntity(PULL.above());
        furnace.setItem(0, new ItemStack(Items.COAL, 64));
        furnace.setItem(2, new ItemStack(Items.GOLD_INGOT, 64));
        HopperBlockEntity.suckInItems(level, hopper);
        add(count(hopper, Items.GOLD_INGOT) == 64 && count(furnace, Items.GOLD_INGOT) == 0
                        && count(furnace, Items.COAL) == 64,
                "native extraction from a furnace uses only its DOWN-exposed output slot");

        furnace.clearContent();
        put(level, PULL.above(), Blocks.AIR.defaultBlockState());
        var loose = new ItemEntity(level, PULL.getX() + .5, PULL.getY() + 1.1, PULL.getZ() + .5,
                new ItemStack(Items.EMERALD, 64));
        level.addFreshEntity(loose); ITEMS.add(loose);
        hopper.clearContent();
        HopperBlockEntity.suckInItems(level, hopper);
        add(count(hopper, Items.EMERALD) == 64 && loose.isRemoved(), "enhanced hopper collects a full world item stack");
    }

    private static void preparePipe(ServerLevel level, List<String> checks) {
        put(level, PIPE.above(), Blocks.BARREL.defaultBlockState());
        put(level, PIPE, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
        put(level, PIPE.relative(Direction.EAST), Blocks.BARREL.defaultBlockState());
        HopperEnhancers.install(hopper(level, PIPE));
        BarrelBlockEntity source = barrel(level, PIPE.above());
        for (int i = 0; i < 4; i++) source.setItem(i, new ItemStack(Items.DIAMOND, 64));

        BlockPos ordinary = new BlockPos(104, 90, 120);
        put(level, ordinary, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
        put(level, ordinary.relative(Direction.EAST), Blocks.BARREL.defaultBlockState());
        put(level, ordinary.above(), Blocks.BARREL.defaultBlockState());
        BarrelBlockEntity ordinarySource = barrel(level, ordinary.above());
        for (int i = 0; i < 4; i++) ordinarySource.setItem(i, new ItemStack(Items.DIAMOND, 64));
        add(HopperEnhancers.enhanced(hopper(level, PIPE)) && !HopperEnhancers.enhanced(hopper(level, ordinary)),
                "only the marked hopper receives accelerated operations");
    }

    private static HopperBlockEntity setupHopper(ServerLevel level, BlockPos pos, Direction facing, boolean enhanced) {
        put(level, pos, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, facing));
        if (pos.equals(PUSH) || pos.equals(PARTIAL) || pos.equals(FULL) || pos.equals(PAUSE))
            put(level, pos.relative(facing), Blocks.BARREL.defaultBlockState());
        var hopper = hopper(level, pos);
        if (enhanced) HopperEnhancers.install(hopper);
        return hopper;
    }

    private static HopperBlockEntity hopper(ServerLevel level, BlockPos pos) {
        return (HopperBlockEntity) level.getBlockEntity(pos);
    }
    private static BarrelBlockEntity barrel(ServerLevel level, BlockPos pos) {
        return (BarrelBlockEntity) level.getBlockEntity(pos);
    }
    private static void put(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        level.setBlock(pos, state, 3);
    }
    private static int count(Container container, net.minecraft.world.item.Item item) {
        int count = 0;
        for (int i = 0; i < container.getContainerSize(); i++)
            if (container.getItem(i).is(item)) count += container.getItem(i).getCount();
        return count;
    }
    private static int total(Container container, net.minecraft.world.item.Item item) { return count(container, item); }
    private static AABB fixtureBounds() { return new AABB(98, 88, 114, 122, 94, 123); }
    private static void add(boolean passed, String message) {
        if (!passed) throw new IllegalStateException("FAIL: " + message);
        if (report != null) report.add("PASS: " + message);
    }
}
