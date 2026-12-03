package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import dev.govnoshevanie2.probe.mixin.ConveyorItemEntityInvoker;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/** Bounded native inventory fixture for conveyor output. */
public final class ConveyorContainerProbe implements ModInitializer {
    private static final BlockPos ORIGIN = new BlockPos(100, 80, 100);
    private ServerLevel level;
    private boolean done;
    private int warmupTicks;
    private int queuePhase;
    private Entity wallProbe;
    private int wallProbeTicks;
    private BlockPos wallBelt;
    private double wallProbeZ;
    private boolean nativeVerticalSweepPending;
    private final List<VerticalSweepCase> verticalSweepCases = new ArrayList<>();
    private ItemEntity mergeRear, mergeFront, differentRear, differentFront, parallelA, parallelB, vanillaA, vanillaB;
    private final List<String> checks = new ArrayList<>();
    private final Set<Long> wasForceLoaded = new HashSet<>();
    private final List<net.minecraft.world.level.ChunkPos> forcedByProbe = new ArrayList<>();

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            forceChunkForProbe(6, 6);
            forceChunkForProbe(7, 6);
            forceChunkForProbe(6, 7);
            forceChunkForProbe(7, 7);
            level.getChunk(6, 6);
            level.getChunk(7, 6);
            level.getChunk(6, 7);
            level.getChunk(7, 7);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null) return;
            if (nativeVerticalSweepPending) {
                try {
                    verifyNativeVerticalSweeps();
                    nativeVerticalSweepPending = false;
                    startBlockedFrontProbe();
                } catch (Throwable error) { finish(error); }
                return;
            }
            if (wallProbe != null) {
                try { tickBlockedFrontProbe(); }
                catch (Throwable error) { finish(error); }
                return;
            }
            if (queuePhase == 1) {
                try { verifyQueues(); finish(null); }
                catch (Throwable error) { finish(error); }
                return;
            }
            if (++warmupTicks < 80) return;
            try {
                for (Direction direction : Direction.values()) directional(direction);
                sameLevelOutputPorts();
                verticalOutputPorts();
                verticalHandoffs();
                partialChest();
                furnaceInputs();
                crafterRecipeAutomation();
                componentCompatibility();
                nonStandardMaxStack();
                fullAndFarStayOutside();
                startNativeVerticalSweeps();
            } catch (Throwable error) {
                finish(error);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("server stopped before conveyor container checks"));
        });
    }

    private void directional(Direction direction) {
        // Give each fixture an independent, collision-free lane in the same forced chunk.
        BlockPos belt = new BlockPos(100 + direction.ordinal() * 3, 80, 100);
        BlockPos output = belt.relative(direction);
        if (direction.getAxis().isHorizontal()) output = output.above();
        placeBelt(belt, direction);
        level.setBlock(output, Blocks.BARREL.defaultBlockState(), 3);
        ItemEntity item = itemAtContact(belt, direction, new ItemStack(Items.DIRT, 5));
        require(Conveyors.work(level, belt, level.getBlockState(belt)), "conveyor reports work for " + direction);
        var container = HopperBlockEntity.getContainerAt(level, output);
        if (container == null || container.getItem(0).getCount() != 5) {
            var outputState = level.getBlockState(output);
            var shape = outputState.getCollisionShape(level, output).bounds();
            var helperContainer = MachineInventory.containerAt(level, output);
            throw new AssertionError("item insertion failed on " + direction + "; belt=" + belt
                    + ", itemPos=" + item.position() + ", itemBox=" + item.getBoundingBox()
                    + ", itemDelta=" + item.getDeltaMovement() + ", output=" + output
                    + ", outputState=" + outputState + ", localShape=" + shape
                    + ", outputChunkLoaded=" + level.hasChunkAt(output)
                    + ", helperContainer=" + (helperContainer == null ? "null"
                    : helperContainer.getClass().getName() + " size=" + helperContainer.getContainerSize())
                    + ", lookedUpContainer=" + (container == null ? "null"
                    : container.getClass().getName() + " size=" + container.getContainerSize())
                    + ", slot0=" + (container == null ? "null" : container.getItem(0)));
        }
        checks.add("item enters adjacent container on " + direction);
        require(item.isRemoved(), "fully inserted item entity is removed once on " + direction);
    }

    private void partialChest() {
        BlockPos belt = new BlockPos(100, 80, 108), output = belt.east().above();
        placeBelt(belt, Direction.EAST);
        var firstHalf = Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.NORTH)
                .setValue(ChestBlock.TYPE, ChestType.LEFT);
        BlockPos secondPos = ChestBlock.getConnectedBlockPos(output, firstHalf);
        var secondHalf = firstHalf.setValue(ChestBlock.TYPE, ChestType.RIGHT);
        level.setBlock(output, firstHalf, 3);
        level.setBlock(secondPos, secondHalf, 3);
        var chest = HopperBlockEntity.getContainerAt(level, output);
        require(chest != null && chest.getContainerSize() == 54,
                "native container lookup joins the double chest at conveyor output");
        for (int i = 0; i < chest.getContainerSize(); i++) chest.setItem(i, new ItemStack(Items.DIRT, 64));
        chest.setItem(0, new ItemStack(Items.DIRT, 60));
        ItemEntity item = itemAtContact(belt, Direction.EAST, new ItemStack(Items.DIRT, 10));
        int entityId = item.getId();
        Conveyors.work(level, belt, level.getBlockState(belt));
        require(chest.getItem(0).getCount() == 64 && item.isAlive() && item.getId() == entityId
                        && item.getItem().getCount() == 6 && item.getDeltaMovement().x == 0
                        && chest.getItem(0).getCount() + item.getItem().getCount() == 70,
                "partial insertion fills chest, conserves remainder, and stops item forward motion");
    }

    private void sameLevelOutputPorts() {
        int checked = 0;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos belt = new BlockPos(100 + checked * 4, 84, 120);
            BlockPos output = belt.relative(direction);
            placeBelt(belt, direction);
            level.setBlock(output, Blocks.CHEST.defaultBlockState()
                    .setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.SINGLE), 3);
            ItemEntity item = new ItemEntity(level, belt.getX() + .5, belt.getY() + 1, belt.getZ() + .5,
                    new ItemStack(Items.DIRT, 5));
            item.setNoGravity(true);
            item.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(item);
            var container = HopperBlockEntity.getContainerAt(level, output);
            require(container != null, "same-level output chest available for " + direction);
            Conveyors.work(level, belt, level.getBlockState(belt));
            require(item.isRemoved() && container.countItem(Items.DIRT) == 5,
                    "speed-one swept port transfers belt-height item into same-level output on " + direction);
            checked++;
        }
        checks.add("same_level_top_port_sweeps_four_horizontal_directions=true");

        BlockPos fullBelt = new BlockPos(116, 84, 120), fullOutput = fullBelt.east();
        placeBelt(fullBelt, Direction.EAST);
        level.setBlock(fullOutput, Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.SINGLE), 3);
        var fullChest = HopperBlockEntity.getContainerAt(level, fullOutput);
        require(fullChest != null, "same-level full chest available");
        for (int slot = 0; slot < fullChest.getContainerSize(); slot++)
            fullChest.setItem(slot, new ItemStack(Items.DIRT, 64));
        ItemEntity stopped = new ItemEntity(level, fullBelt.getX() + .5, fullBelt.getY() + 1,
                fullBelt.getZ() + .5, new ItemStack(Items.DIRT, 3));
        stopped.setNoGravity(true);
        level.addFreshEntity(stopped);
        Conveyors.work(level, fullBelt, level.getBlockState(fullBelt));
        require(stopped.isAlive() && stopped.getItem().getCount() == 3 && stopped.getDeltaMovement().x == 0,
                "full same-level output stops without losing or duplicating the item");
        checks.add("same_level_full_container_blocks_item=true");
    }

    private void verticalOutputPorts() {
        BlockPos up = new BlockPos(100, 84, 116), upOutput = up.above();
        placeBelt(up, Direction.UP);
        level.setBlock(upOutput, Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.SINGLE), 3);
        var upChest = HopperBlockEntity.getContainerAt(level, upOutput);
        ItemEntity upward = verticalPortItem(up, 1.04, new ItemStack(Items.DIRT, 5));
        require(upChest != null, "vertical upward output chest is available");
        Conveyors.work(level, up, level.getBlockState(up));
        require(upward.isRemoved() && upChest.countItem(Items.DIRT) == 5,
                "speed-one upward belt sweeps a side-offset item into the chest above");

        BlockPos down = new BlockPos(104, 84, 116), downOutput = down.below();
        placeBelt(down, Direction.DOWN);
        level.setBlock(downOutput, Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.SINGLE), 3);
        var downChest = HopperBlockEntity.getContainerAt(level, downOutput);
        require(downChest != null, "vertical downward output chest is available");
        for (int slot = 0; slot < downChest.getContainerSize(); slot++)
            downChest.setItem(slot, new ItemStack(Items.DIRT, 64));
        downChest.setItem(0, new ItemStack(Items.DIRT, 62));
        ItemEntity downward = verticalPortItem(down, 1.04, new ItemStack(Items.DIRT, 5));
        Conveyors.work(level, down, level.getBlockState(down));
        require(downward.isAlive() && downward.getItem().getCount() == 3
                        && downChest.getItem(0).getCount() == 64 && downward.getDeltaMovement().y == 0
                        && downChest.getItem(0).getCount() + downward.getItem().getCount() == 67,
                "downward side-offset port preserves partial remainder and stops its vertical motion");

        BlockPos fullBelt = new BlockPos(108, 84, 116), fullOutput = fullBelt.above();
        placeBelt(fullBelt, Direction.UP);
        level.setBlock(fullOutput, Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.SINGLE), 3);
        var fullChest = HopperBlockEntity.getContainerAt(level, fullOutput);
        require(fullChest != null, "vertical full output chest is available");
        for (int slot = 0; slot < fullChest.getContainerSize(); slot++)
            fullChest.setItem(slot, new ItemStack(Items.DIRT, 64));
        ItemEntity full = verticalPortItem(fullBelt, 1.04, new ItemStack(Items.DIRT, 2));
        Conveyors.work(level, fullBelt, level.getBlockState(fullBelt));
        require(full.isAlive() && full.getItem().getCount() == 2 && full.getDeltaMovement().y == 0,
                "upward full output preserves and stops the side-offset item");
        checks.add("vertical_ports_side_offset_full_partial=true");
    }

    /** Reproduces an item rising beside the belt into a furnace on the real swept path. */
    private void startNativeVerticalSweeps() {
        verticalSweepCases.clear();
        for (Direction direction : List.of(Direction.UP, Direction.DOWN)) {
            int beltY = direction == Direction.UP ? 84 : 85;
            int z = direction == Direction.UP ? 112 : 120;
            int x = 100;
            for (var ingredient : List.of(Items.RAW_IRON, Items.IRON_ORE, Content.ORE_ITEM)) {
                addNativeVerticalSweep(new BlockPos(x, beltY, z), direction, ingredient, 63, true, true);
                addNativeVerticalSweep(new BlockPos(x + 2, beltY, z), direction, ingredient, 64, true, true);
                x += 4;
            }
        }
        addNativeVerticalSweep(new BlockPos(116, 84, 104), Direction.UP, Items.RAW_IRON, 63, false, false);
        addNativeVerticalSweep(new BlockPos(120, 85, 104), Direction.DOWN, Content.ORE_ITEM, 63, false, false);
        nativeVerticalSweepPending = true;
        checks.add("native_vertical_sweep_furnace_cases_started=14");
    }

    private void addNativeVerticalSweep(BlockPos belt, Direction direction, net.minecraft.world.item.Item ingredient,
                                        int existingInput, boolean targetOnPath, boolean expectContact) {
        placeBelt(belt, direction);
        BlockPos directOutput = belt.relative(direction);
        level.setBlock(directOutput, Blocks.AIR.defaultBlockState(), 3);
        BlockPos furnacePos = targetOnPath
                ? new BlockPos(belt.getX() + 1, directOutput.getY(), belt.getZ())
                : new BlockPos(belt.getX() + 2, directOutput.getY(), belt.getZ());
        level.setBlock(furnacePos, Blocks.FURNACE.defaultBlockState(), 3);
        Container furnace = HopperBlockEntity.getContainerAt(level, furnacePos);
        require(furnace != null, "native furnace loads at vertical sweep fixture " + furnacePos);
        furnace.clearContent();
        furnace.setItem(0, new ItemStack(ingredient, existingInput));

        double itemY = direction == Direction.UP ? belt.getY() + .74 : belt.getY() + .5;
        ItemEntity item = new ItemEntity(level, belt.getX() + 1.125, itemY, belt.getZ() + .5,
                new ItemStack(ingredient, 5));
        item.setNoGravity(true);
        item.setDeltaMovement(Vec3.ZERO);
        level.addFreshEntity(item);
        var targetShape = level.getBlockState(furnacePos).getCollisionShape(level, furnacePos).bounds();
        var targetBox = new net.minecraft.world.phys.AABB(furnacePos.getX() + targetShape.minX,
                furnacePos.getY() + targetShape.minY, furnacePos.getZ() + targetShape.minZ,
                furnacePos.getX() + targetShape.maxX, furnacePos.getY() + targetShape.maxY,
                furnacePos.getZ() + targetShape.maxZ);
        var swept = item.getBoundingBox().expandTowards(0, direction.getStepY(), 0);
        require(swept.intersects(targetBox) == targetOnPath,
                "vertical furnace fixture uses actual swept-box contact, not expanded telekinesis " + furnacePos);
        require(MachineInventory.containerAt(level, directOutput) == null,
                "the direct vertical output cell is empty; furnace is side-offset " + furnacePos);
        require(Conveyors.work(level, belt, level.getBlockState(belt)),
                "vertical belt ticks native furnace item at " + belt + " toward " + direction);
        verticalSweepCases.add(new VerticalSweepCase(belt, item, furnace, ingredient,
                existingInput, expectContact, itemY, direction));
    }

    /** Runs after a real server entity tick has applied the velocity set by the belt. */
    private void verifyNativeVerticalSweeps() {
        for (VerticalSweepCase fixture : verticalSweepCases) {
            ItemEntity item = fixture.item;
            int input = fixture.furnace.getItem(0).getCount();
            int expectedInput = fixture.existingInput + (fixture.expectContact && fixture.existingInput == 63 ? 1 : 0);
            int expectedRemainder = 5 - (fixture.expectContact && fixture.existingInput == 63 ? 1 : 0);
            String fixtureState = "ingredient=" + fixture.ingredient + " direction=" + fixture.direction
                    + " belt=" + fixture.belt + " itemPos=" + item.position()
                    + " itemCount=" + item.getItem().getCount() + " inputCount=" + input
                    + " itemVelocity=" + item.getDeltaMovement();
            require(item.isAlive() && item.getItem().getCount() == expectedRemainder,
                    "vertical furnace contact conserves native item remainder " + fixtureState);
            require(input == expectedInput,
                    "vertical furnace accepts only available slot capacity " + fixtureState);
            if (fixture.expectContact) {
                require(Math.abs(item.getY() - fixture.startY) < .1 && Math.abs(item.getDeltaMovement().y) < .01,
                        "full/partial furnace contact stops the item on the swept side face " + fixture.direction);
            } else {
                double moved = item.getY() - fixture.startY;
                require(fixture.furnace.getItem(0).getCount() == fixture.existingInput
                                && (fixture.direction == Direction.UP ? moved > .4 : moved < -.4),
                        "adjacent furnace outside the actual swept footprint does not capture or stop the item");
            }
        }
        checks.add("native_vertical_offset_furnace_raw_iron_custom_ore_full_partial_no_telekinesis=true");
    }

    private record VerticalSweepCase(BlockPos belt, ItemEntity item, Container furnace,
                                     net.minecraft.world.item.Item ingredient, int existingInput,
                                     boolean expectContact, double startY, Direction direction) { }

    private ItemEntity verticalPortItem(BlockPos belt, double xOffset, ItemStack stack) {
        ItemEntity item = new ItemEntity(level, belt.getX() + xOffset, belt.getY() + .5,
                belt.getZ() + .5, stack);
        item.setNoGravity(true);
        level.addFreshEntity(item);
        require(item.getBoundingBox().inflate(.035, 0, .035).intersects(new net.minecraft.world.phys.AABB(belt)),
                "vertical port fixture is resident just outside the belt side");
        return item;
    }

    private void startBlockedFrontProbe() {
        wallBelt = new BlockPos(116, 84, 108);
        placeBelt(wallBelt, Direction.EAST);
        BlockPos wall = wallBelt.east().above();
        level.setBlock(wall, Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(wall.above(), Blocks.STONE.defaultBlockState(), 3);
        wallProbe = net.minecraft.world.entity.EntityTypes.PIG.create(level,
                net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        require(wallProbe != null, "native pig for conveyor wall test is available");
        wallProbe.setNoGravity(true);
        wallProbe.setPos(wallBelt.getX() + .5, wallBelt.getY() + 1, wallBelt.getZ() + .72);
        wallProbeZ = wallProbe.getZ();
        wallProbe.setDeltaMovement(0, .001, 0);
        level.addFreshEntity(wallProbe);
        wallProbeTicks = 0;
    }

    private void tickBlockedFrontProbe() {
        if (wallProbeTicks >= 20) {
            checks.add("blocked_front_preserves_center_and_vertical_motion_for_20_ticks=true");
            wallProbe.discard();
            wallProbe = null;
            prepareQueues();
            return;
        }
        wallProbe.setDeltaMovement(0, .001, 0);
        require(Conveyors.work(level, wallBelt, level.getBlockState(wallBelt)),
                "powered wall fixture receives belt work on tick " + wallProbeTicks);
        Vec3 movement = wallProbe.getDeltaMovement();
        require(Math.abs(movement.x) < 1.0E-6 && Math.abs(movement.z) < 1.0E-6
                        && Math.abs(movement.y - .001) < 1.0E-6,
                "blocked forward sweep stops both horizontal components and retains vertical motion");
        wallProbe.move(MoverType.SELF, movement);
        require(wallProbe.getBoundingBox().maxX <= wallBelt.east().getX() + 1.001
                        && Math.abs(wallProbe.getZ() - wallProbeZ) < 1.0E-4,
                "native entity movement neither penetrates wall nor oscillates laterally");
        wallProbeTicks++;
    }

    private void verticalHandoffs() {
        BlockPos up = new BlockPos(112, 80, 104);
        placeBelt(up.below(), Direction.UP);
        placeBelt(up, Direction.EAST);
        ItemEntity ascending = new ItemEntity(level, 112.5, 81, 104.5, new ItemStack(Items.DIRT));
        ascending.setNoGravity(true);
        ascending.setDeltaMovement(0, 1, 0);
        level.addFreshEntity(ascending);
        Conveyors.work(level, up, level.getBlockState(up));
        Vec3 upVelocity = ascending.getDeltaMovement();
        require(upVelocity.x > .9 && Math.abs(upVelocity.y) < .001,
                "upper horizontal conveyor cancels inherited upward speed from the riser");
        double startX = ascending.getX(), startY = ascending.getY();
        ascending.move(MoverType.SELF, upVelocity);
        require(ascending.getX() > startX + .8 && Math.abs(ascending.getY() - startY) < .001,
                "native item movement carries the ascending item across the upper belt surface");

        var pig = net.minecraft.world.entity.EntityTypes.PIG.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        require(pig != null, "native pig fixture is available for the conveyor handoff");
        pig.setPos(112.5, 81, 104.5);
        pig.setDeltaMovement(0, 1, 0);
        level.addFreshEntity(pig);
        Conveyors.work(level, up, level.getBlockState(up));
        Vec3 pigVelocity = pig.getDeltaMovement();
        require(pigVelocity.x > .9 && Math.abs(pigVelocity.y) < .001,
                "upper horizontal conveyor transfers a mob without vertical launch speed");
        double pigX = pig.getX(), pigY = pig.getY();
        pig.move(MoverType.SELF, pigVelocity);
        require(pig.getX() > pigX + .8 && Math.abs(pig.getY() - pigY) < .001,
                "native mob movement carries the mob across the upper belt surface");

        BlockPos down = new BlockPos(116, 80, 104);
        placeBelt(down, Direction.EAST);
        placeBelt(down.above(), Direction.DOWN);
        ItemEntity descending = new ItemEntity(level, 116.5, 81, 104.5, new ItemStack(Items.DIRT));
        descending.setNoGravity(true);
        descending.setDeltaMovement(0, -1, 0);
        level.addFreshEntity(descending);
        Conveyors.work(level, down, level.getBlockState(down));
        require(descending.getDeltaMovement().x > .9 && Math.abs(descending.getDeltaMovement().y) < .001,
                "lower horizontal conveyor cancels inherited downward speed from the drop");
    }

    private void componentCompatibility() {
        var named = new ItemStack(Items.DIRT);
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("fixture"));
        var incoming = named.copyWithCount(2);
        BlockPos pos = new BlockPos(108, 80, 108);
        level.setBlock(pos, Blocks.BARREL.defaultBlockState(), 3);
        var container = HopperBlockEntity.getContainerAt(level, pos);
        for (int i = 1; i < container.getContainerSize(); i++) container.setItem(i, new ItemStack(Items.DIRT, 64));
        container.setItem(0, named.copyWithCount(63));
        int moved = MachineInventory.insert(container, incoming, null);
        require(moved == 1 && container.getItem(0).getCount() == 64 && incoming.getCount() == 1,
                "matching components merge only to the effective stack maximum");
        ItemStack different = new ItemStack(Items.DIRT, 1);
        int rejected = MachineInventory.insert(container, different, null);
        require(rejected == 0 && different.getCount() == 1,
                "items with different components do not merge");
    }

    private void furnaceInputs() {
        BlockPos pos = new BlockPos(108, 80, 112);
        for (var block : java.util.List.of(Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER)) {
            level.setBlock(pos, block.defaultBlockState(), 3);
            var furnace = HopperBlockEntity.getContainerAt(level, pos);
            var ingredient = block == Blocks.SMOKER ? Items.BEEF : Items.RAW_IRON;
            for (Direction face : Direction.values()) {
                furnace.clearContent();
                var fuel = new ItemStack(Items.COAL, 7);
                require(MachineInventory.insert(furnace, fuel, face) == 7 && furnace.getItem(1).getCount() == 7
                        && furnace.getItem(0).isEmpty() && furnace.getItem(2).isEmpty(),
                        block + " routes fuel only to fuel slot from " + face);
                var input = new ItemStack(ingredient, 5);
                require(MachineInventory.insert(furnace, input, face) == 5 && furnace.getItem(0).is(ingredient)
                        && furnace.getItem(2).isEmpty(), block + " routes its native recipe ingredient from " + face);
                var dirt = new ItemStack(Items.DIRT);
                require(MachineInventory.insert(furnace, dirt, face) == 0 && dirt.getCount() == 1,
                        block + " rejects items without fuel/recipe from " + face);
            }
            furnace.clearContent();
            var wrong = new ItemStack(block == Blocks.SMOKER ? Items.RAW_IRON : Items.BEEF);
            if (block != Blocks.FURNACE)
                require(MachineInventory.insert(furnace, wrong, Direction.UP) == 0 && furnace.isEmpty(),
                        block + " rejects a recipe belonging to a different furnace type");
            furnace.setItem(1, new ItemStack(Items.COAL, 62));
            var extra = new ItemStack(Items.COAL, 8);
            require(MachineInventory.insert(furnace, extra, Direction.UP) == 2 && extra.getCount() == 6
                    && furnace.getItem(1).getCount() == 64 && furnace.getItem(0).isEmpty(),
                    block + " keeps partial fuel remainder and never spills fuel into input");
        }
        level.setBlock(pos, Blocks.FURNACE.defaultBlockState(), 3);
        var furnace = HopperBlockEntity.getContainerAt(level, pos);
        furnace.clearContent();
        var log = new ItemStack(Items.OAK_LOG);
        require(MachineInventory.insert(furnace, log, Direction.UP) == 1 && furnace.getItem(1).is(Items.OAK_LOG)
                        && furnace.getItem(0).isEmpty(), "fuel takes precedence for an item that can also be smelted");
        BlockPos belt = new BlockPos(116, 80, 112), output = belt.east().above();
        placeBelt(belt, Direction.EAST);
        level.setBlock(output, Blocks.FURNACE.defaultBlockState(), 3);
        var actual = itemAtContact(belt, Direction.EAST, new ItemStack(Items.RAW_IRON, 9));
        require(Conveyors.work(level, belt, level.getBlockState(belt)) && actual.isRemoved()
                        && HopperBlockEntity.getContainerAt(level, output).getItem(0).getCount() == 9,
                "real horizontal conveyor inserts smelting ingredient into input rather than fuel slot");
    }

    private void nonStandardMaxStack() {
        BlockPos pos = new BlockPos(112, 80, 108);
        level.setBlock(pos, Blocks.BARREL.defaultBlockState(), 3);
        var container = HopperBlockEntity.getContainerAt(level, pos);
        for (int i = 0; i < container.getContainerSize(); i++) container.setItem(i, new ItemStack(Items.DIRT, 64));
        container.setItem(0, ItemStack.EMPTY);
        ItemStack incoming = new ItemStack(Items.EGG, 64);
        incoming.set(net.minecraft.core.component.DataComponents.MAX_STACK_SIZE, 16);
        int moved = MachineInventory.insert(container, incoming, null);
        require(moved == 16 && container.getItem(0).getCount() == 16 && incoming.getCount() == 48,
                "oversized input respects the item's native 16-item maximum");
    }

    private void crafterRecipeAutomation() {
        BlockPos pos = new BlockPos(118, 80, 100);
        level.setBlock(pos, Blocks.CRAFTER.defaultBlockState(), 3);
        var crafter = (CrafterBlockEntity) level.getBlockEntity(pos);
        require(crafter != null, "native crafter block entity loads");
        for (int slot = 0; slot < 9; slot++) if (slot != 0 && slot != 3) crafter.setSlotState(slot, false);
        crafter.setItem(0, new ItemStack(Items.OAK_PLANKS, 2));
        crafter.setItem(3, new ItemStack(Items.OAK_PLANKS, 2));
        Vec3 baselinePoint = Vec3.atCenterOf(pos).add(0, 4, 0);
        long ejectionSeed = 0x43524146544552L;
        level.getRandom().setSeed(ejectionSeed);
        net.minecraft.core.dispenser.DefaultDispenseItemBehavior.spawnItem(level,
                new ItemStack(Items.STICK, 4), 6, Direction.WEST, baselinePoint);
        var baselineDrop = level.getEntitiesOfClass(ItemEntity.class,
                net.minecraft.world.phys.AABB.ofSize(baselinePoint, 2, 2, 2), e -> e.getItem().is(Items.STICK)).getFirst();
        Vec3 vanillaEjection = baselineDrop.getDeltaMovement();
        baselineDrop.discard();
        level.getRandom().setSeed(ejectionSeed);
        ItemStack offered = new ItemStack(Items.OAK_PLANKS, 2);
        int inserted = MachineInventory.insertCrafter(crafter, offered, level, Direction.EAST);
        require(inserted == 2 && offered.isEmpty() && crafter.getItem(0).getCount() == 1
                        && crafter.getItem(3).getCount() == 1,
                "native crafter distributes the full stack evenly and crafts the maximum batch while retaining templates");
        var sticks = level.getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(pos).inflate(2), e -> e.getItem().is(Items.STICK));
        require(sticks.stream().anyMatch(e -> e.getX() < pos.getX() + .5)
                        && sticks.stream().mapToInt(e -> e.getItem().getCount()).sum() == 8,
                "native crafter output uses the side opposite the last conveyor input face");
        Vec3 craftedEjection = sticks.stream().min(java.util.Comparator.comparingInt(ItemEntity::getId))
                .orElseThrow().getDeltaMovement();
        require(craftedEjection.distanceToSqr(vanillaEjection.scale(.5)) < 1.0E-12,
                "actual crafted output halves native launch velocity and random spread without changing dispenser ejection");
        require(crafter.isSlotDisabled(1) && crafter.getItem(1).isEmpty(),
                "disabled unused crafter slots remain empty during automation");

        BlockPos batchPos = pos.west(4);
        level.setBlock(batchPos, Blocks.CRAFTER.defaultBlockState(), 3);
        var batchCrafter = (CrafterBlockEntity) level.getBlockEntity(batchPos);
        require(batchCrafter != null, "nine-slot native crafter loads for batch limit probe");
        batchCrafter.setItem(0, new ItemStack(Items.WHEAT, 2));
        for (int slot = 1; slot < 9; slot++) batchCrafter.setItem(slot, new ItemStack(Items.WHEAT));
        for (int insertion = 0; insertion < 10; insertion++) {
            ItemStack wheat = new ItemStack(Items.WHEAT, 64);
            require(MachineInventory.insertCrafter(batchCrafter, wheat, level, Direction.EAST) > 0 && wheat.isEmpty(),
                    "crafter distributes each full incoming stack across its enabled template slots");
        }
        var hayBales = level.getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(batchPos).inflate(2), e -> e.getItem().is(Items.HAY_BLOCK));
        require(hayBales.stream().mapToInt(e -> e.getItem().getCount()).sum() == 64,
                "repeated conveyor insertions share a strict 64-craft budget for the game tick");
        for (int slot = 0; slot < 9; slot++) require(batchCrafter.getItem(slot).getCount() >= 1,
                "batch crafting retains a template in every enabled slot");
        int remainingWheat = java.util.stream.IntStream.range(0, 9)
                .map(slot -> batchCrafter.getItem(slot).getCount()).sum();
        require(remainingWheat + 9 * 64 == 10 + 10 * 64,
                "batch distribution and crafting conserve every incoming ingredient");
        int low = java.util.stream.IntStream.range(0, 9).map(slot -> batchCrafter.getItem(slot).getCount()).min().orElseThrow();
        int high = java.util.stream.IntStream.range(0, 9).map(slot -> batchCrafter.getItem(slot).getCount()).max().orElseThrow();
        require(high - low <= 1, "uneven template stacks finish balanced within one item");

        BlockPos wrongPos = pos.east(3);
        level.setBlock(wrongPos, Blocks.CRAFTER.defaultBlockState(), 3);
        var wrong = (CrafterBlockEntity) level.getBlockEntity(wrongPos);
        for (int slot = 0; slot < 9; slot++) if (slot != 4) wrong.setSlotState(slot, false);
        wrong.setItem(4, new ItemStack(Items.DIAMOND));
        ItemStack conflicting = new ItemStack(Items.NETHER_STAR);
        require(MachineInventory.insertCrafter(wrong, conflicting, level, Direction.WEST) == 0
                        && conflicting.getCount() == 1 && wrong.getItem(4).getCount() == 1,
                "native recipe resolution rejects an incompatible occupied-slot pair without changing inventory");

        BlockPos unplannedPos = pos.east(4);
        level.setBlock(unplannedPos, Blocks.CRAFTER.defaultBlockState(), 3);
        var unplanned = (CrafterBlockEntity) level.getBlockEntity(unplannedPos);
        unplanned.setItem(4, new ItemStack(Items.OAK_PLANKS));
        ItemStack mixedWood = new ItemStack(Items.SPRUCE_PLANKS);
        require(MachineInventory.insertCrafter(unplanned, mixedWood, level, Direction.WEST) == 0
                        && mixedWood.getCount() == 1 && unplanned.getItem(4).getCount() == 1
                        && unplanned.getItem(5).isEmpty(),
                "conveyor leaves an enabled empty crafter slot untouched");

        BlockPos taggedPos = pos.east(2);
        level.setBlock(taggedPos, Blocks.CRAFTER.defaultBlockState(), 3);
        var taggedCrafter = (CrafterBlockEntity) level.getBlockEntity(taggedPos);
        for (int slot = 0; slot < 9; slot++) if (slot != 0 && slot != 3) taggedCrafter.setSlotState(slot, false);
        ItemStack namedPlank = new ItemStack(Items.OAK_PLANKS, 2);
        namedPlank.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("template"));
        taggedCrafter.setItem(0, namedPlank.copy());
        taggedCrafter.setItem(3, namedPlank.copy());
        ItemStack plainPlank = new ItemStack(Items.OAK_PLANKS);
        require(MachineInventory.insertCrafter(taggedCrafter, plainPlank, level, Direction.EAST) == 0
                        && plainPlank.getCount() == 1 && taggedCrafter.getItem(0).getCount() == 2
                        && taggedCrafter.getItem(3).getCount() == 2,
                "crafter ingredient stacks with conflicting components are never combined");
    }

    private void prepareQueues() {
        BlockPos mergeBelt = new BlockPos(100, 80, 112);
        BlockPos differentBelt = new BlockPos(104, 80, 112);
        BlockPos parallelOne = new BlockPos(108, 80, 112), parallelTwo = parallelOne.south();
        placeBelt(mergeBelt, Direction.EAST);
        placeBelt(differentBelt, Direction.EAST);
        placeBelt(parallelOne, Direction.EAST);
        placeBelt(parallelTwo, Direction.EAST);
        mergeRear = queueItem(mergeBelt, .22, .5, Items.DIRT, 3);
        mergeFront = queueItem(mergeBelt, .68, .5, Items.DIRT, 4);
        differentRear = queueItem(differentBelt, .20, .5, Items.DIRT, 2);
        differentFront = queueItem(differentBelt, .62, .5, Items.STONE, 1);
        parallelA = queueItem(parallelOne, .5, .5, Items.DIRT, 2);
        parallelB = queueItem(parallelTwo, .5, .5, Items.DIRT, 2);
        vanillaA = queueItem(new BlockPos(117, 80, 112), .45, .5, Items.DIRT, 2);
        vanillaB = queueItem(new BlockPos(117, 80, 112), .55, .5, Items.DIRT, 3);
        vanillaA.setNoPickUpDelay();
        vanillaB.setNoPickUpDelay();
        require(!Conveyors.isResident(vanillaA) && !Conveyors.isResident(vanillaB),
                "ordinary merge fixtures are outside every belt's resident area");
        ((ConveyorItemEntityInvoker) (Object) vanillaA).gv2$invokeTryToMerge(vanillaB);
        ItemEntity vanillaSurvivor = vanillaA.isRemoved() ? vanillaB : vanillaA;
        require((vanillaA.isRemoved() || vanillaB.isRemoved()) && vanillaSurvivor.getItem().getCount() == 5,
                "direct native off-belt tryToMerge remains enabled for compatible items");
        require(Conveyors.isResident(differentRear),
                "item on an unpowered conveyor is resident before the conveyor work hook runs");
        for (ItemEntity item : List.of(mergeRear, mergeFront, differentRear, differentFront, parallelA, parallelB))
            Conveyors.markResident(item, BlockPos.containing(item.getX(), mergeBelt.getY(), item.getZ()), level.getGameTime());
        queuePhase = 1;
    }

    private ItemEntity queueItem(BlockPos belt, double offsetX, double offsetZ, net.minecraft.world.item.Item item, int count) {
        ItemEntity entity = new ItemEntity(level, belt.getX() + offsetX, belt.getY() + 1, belt.getZ() + offsetZ,
                new ItemStack(item, count));
        entity.setNoGravity(true);
        entity.setDeltaMovement(Vec3.ZERO);
        level.addFreshEntity(entity);
        return entity;
    }

    private void verifyQueues() {
        for (BlockPos belt : List.of(new BlockPos(100, 80, 112), new BlockPos(104, 80, 112),
                new BlockPos(108, 80, 112), new BlockPos(108, 80, 113)))
            Conveyors.work(level, belt, level.getBlockState(belt));
        require(mergeRear.isRemoved() && mergeFront.getItem().getCount() == 7,
                "same-belt compatible rear stack merges forward into the front stack");
        require(differentRear.isAlive() && differentFront.isAlive() && differentRear.getDeltaMovement().x == 0,
                "different item queue stops behind the leading item without merging");
        require(parallelA.isAlive() && parallelB.isAlive() && parallelA.getItem().getCount() == 2
                        && parallelB.getItem().getCount() == 2,
                "nearby parallel belts do not merge compatible item stacks");
        ItemEntity stillOnBelt = differentRear.isAlive() ? differentRear : differentFront;
        stillOnBelt.setPos(120.5, 81.0, 113.5);
        Conveyors.markResident(stillOnBelt, new BlockPos(104, 80, 112), level.getGameTime() - 2);
        require(!Conveyors.isResident(stillOnBelt), "belt lifetime and merge protection expire after the item leaves");
    }

    private void fullAndFarStayOutside() {
        BlockPos belt = new BlockPos(116, 80, 108), output = belt.east().above();
        placeBelt(belt, Direction.EAST);
        level.setBlock(output, Blocks.BARREL.defaultBlockState(), 3);
        var container = HopperBlockEntity.getContainerAt(level, output);
        for (int i = 0; i < container.getContainerSize(); i++) container.setItem(i, new ItemStack(Items.DIRT, 64));
        ItemEntity full = new ItemEntity(level, belt.getX() + .5, 81, belt.getZ() + .5,
                new ItemStack(Items.DIRT));
        full.setNoGravity(true);
        level.addFreshEntity(full);
        full.move(MoverType.SELF, new Vec3(.375, 0, 0));
        Conveyors.work(level, belt, level.getBlockState(belt));
        require(full.isAlive() && full.getItem().getCount() == 1 && full.getDeltaMovement().x == 0,
                "full container preserves item and blocks forward conveyor motion");
        container.setItem(0, ItemStack.EMPTY);
        ItemEntity arriving = new ItemEntity(level, belt.getX() + .5, 81, belt.getZ() + .5,
                new ItemStack(Items.DIRT));
        arriving.setNoGravity(true);
        level.addFreshEntity(arriving);
        arriving.move(MoverType.SELF, new Vec3(.375, 0, 0));
        Conveyors.work(level, belt, level.getBlockState(belt));
        require(arriving.isRemoved() && container.getItem(0).getCount() == 1,
                "collided item enters the barrel on its contact face despite zeroed motion");

        BlockPos farBelt = new BlockPos(120, 80, 108), farOutput = farBelt.east(3).above();
        placeBelt(farBelt, Direction.EAST);
        level.setBlock(farOutput, Blocks.BARREL.defaultBlockState(), 3);
        var farContainer = HopperBlockEntity.getContainerAt(level, farOutput);
        ItemEntity far = new ItemEntity(level, farBelt.getX() + .5, 81, farBelt.getZ() + .5,
                new ItemStack(Items.DIRT));
        far.setNoGravity(true);
        far.setDeltaMovement(.1, 0, 0);
        level.addFreshEntity(far);
        require(Conveyors.work(level, farBelt, level.getBlockState(farBelt))
                        && far.isAlive() && far.getItem().getCount() == 1 && farContainer.isEmpty(),
                "far item is not inserted before reaching the output face");
    }

    private void placeBelt(BlockPos pos, Direction direction) {
        level.setBlock(pos, Content.MECHANICAL_CONVEYOR.defaultBlockState()
                .setValue(BlockStateProperties.FACING, direction), 3);
    }

    private void forceChunkForProbe(int x, int z) {
        var chunk = new net.minecraft.world.level.ChunkPos(x, z);
        long packed = chunk.pack();
        if (level.getForceLoadedChunks().contains(packed)) {
            wasForceLoaded.add(packed);
        } else if (level.setChunkForced(x, z, true)) {
            forcedByProbe.add(chunk);
        }
    }

    private ItemEntity itemAtContact(BlockPos belt, Direction direction, ItemStack stack) {
        BlockPos output = belt.relative(direction);
        if (direction.getAxis().isHorizontal()) output = output.above();
        var shape = level.getBlockState(output).getCollisionShape(level, output).bounds();
        ItemEntity item = new ItemEntity(level, belt.getX() + .5, belt.getY() + 1, belt.getZ() + .5, stack);
        double x = output.getX() + shape.minX + (shape.maxX - shape.minX) / 2;
        double y = output.getY() + shape.minY;
        double z = output.getZ() + shape.minZ + (shape.maxZ - shape.minZ) / 2;
        if (direction.getAxis() == Direction.Axis.X) {
            double face = output.getX() + (direction == Direction.EAST ? shape.minX : shape.maxX);
            x = face - direction.getStepX() * item.getBbWidth() / 2;
        } else if (direction.getAxis() == Direction.Axis.Z) {
            double face = output.getZ() + (direction == Direction.SOUTH ? shape.minZ : shape.maxZ);
            z = face - direction.getStepZ() * item.getBbWidth() / 2;
        } else if (direction == Direction.UP) {
            y = output.getY() + shape.minY - item.getBbHeight();
        } else {
            y = output.getY() + shape.maxY;
        }
        item.setPos(x, y, z);
        item.setNoGravity(true);
        item.setDeltaMovement(direction.getStepX() * .1, direction.getStepY() * .1, direction.getStepZ() * .1);
        level.addFreshEntity(item);
        return item;
    }

    private void require(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
        checks.add(description);
    }

    private void finish(Throwable error) {
        if (done) return;
        done = true;
        if (error != null) error.printStackTrace();
        if (level != null) {
            for (int x = 99; x <= 124; x++) for (int y = 79; y <= 86; y++) for (int z = 99; z <= 124; z++)
            {
                var pos = new BlockPos(x, y, z);
                if (level.getBlockEntity(pos) instanceof net.minecraft.world.Container container) container.clearContent();
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
            for (var entity : level.getEntitiesOfClass(ItemEntity.class,
                    new net.minecraft.world.phys.AABB(ORIGIN).inflate(40, 8, 24))) entity.discard();
            if (wallProbe != null) wallProbe.discard();
            for (var chunk : forcedByProbe)
                if (!wasForceLoaded.contains(chunk.pack())) level.setChunkForced(chunk.x(), chunk.z(), false);
        }
        try {
            var result = new LinkedHashMap<String, Object>();
            result.put("status", error == null ? "PASS" : "FAIL");
            result.put("checks", checks);
            if (error != null) result.put("error", error.toString());
            Files.writeString(Path.of(System.getProperty("gv2.beamWork"), "conveyor-container.json"),
                    new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(result));
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
