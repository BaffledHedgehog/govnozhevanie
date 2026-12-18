package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.FrontAndTop;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native recipe execution must preserve the player's orientation, including rolled vertical crafters. */
public final class CrafterOrientationProbe implements ModInitializer {
    private static final BlockPos CASE = new BlockPos(8, 280, 8);
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private ServerLevel level;
    private boolean forced, done;
    private int age;
    private FrontAndTop lastOrientation;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            forced = level.getForceLoadedChunks().contains(0L);
            level.setChunkForced(0, 0, true); level.getChunk(0, 0);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++age < 40) return;
            try {
                if (age == 40) matrix();
                if (age == 48) {
                    orientation(lastOrientation, "after native crafting animation ticks");
                    finish("");
                }
            } catch (Throwable failure) { failure.printStackTrace(); finish(failure.toString()); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done) finish("early stop"); });
    }

    private void matrix() {
        for (FrontAndTop orientation : FrontAndTop.values()) for (Direction input : Direction.values()) {
            clear();
            put(CASE, Blocks.CRAFTER.defaultBlockState().setValue(BlockStateProperties.ORIENTATION, orientation));
            for (Direction side : Direction.values()) put(CASE.relative(side), Blocks.BARREL.defaultBlockState());
            var crafter = (CrafterBlockEntity) level.getBlockEntity(CASE);
            for (int slot = 1; slot < 9; slot++) crafter.setSlotState(slot, false);
            crafter.setItem(0, new ItemStack(Items.OAK_LOG));
            var offered = new ItemStack(Items.OAK_LOG, 3);
            String label = orientation + " input=" + input;
            check(MachineInventory.insertCrafter(crafter, offered, level, input) == 3 && offered.isEmpty()
                    && crafter.getItem(0).getCount() == 1, "native batch preserves recipe sample: " + label);
            orientation(orientation, "successful input: " + label);
            check(output(orientation.front()) == 12 && totalOutput() == 12,
                    "batch exits player's front only: " + label);

            var rejected = new ItemStack(Items.COBBLESTONE);
            check(MachineInventory.insertCrafter(crafter, rejected, level, input.getOpposite()) == 0
                    && rejected.getCount() == 1 && totalOutput() == 12, "rejected input stays intact: " + label);
            orientation(orientation, "rejected input: " + label);

            crafter.setItem(0, new ItemStack(Items.OAK_LOG, 3));
            MachineInventory.resumeCrafter(crafter, level);
            orientation(orientation, "resume without incoming item: " + label);
            check(output(orientation.front()) == 20 && totalOutput() == 20 && crafter.getItem(0).getCount() == 1,
                    "resume preserves sample and player's output: " + label);

            // A later player rotation must take precedence over the saved conveyor input face.
            lastOrientation = orientation.front() == Direction.SOUTH ? FrontAndTop.UP_WEST : FrontAndTop.SOUTH_UP;
            put(CASE, level.getBlockState(CASE).setValue(BlockStateProperties.ORIENTATION, lastOrientation));
            crafter.setItem(0, new ItemStack(Items.OAK_LOG, 2));
            MachineInventory.resumeCrafter(crafter, level);
            orientation(lastOrientation, "player rotation followed by resume: " + label);
            check(output(lastOrientation.front()) == 4 && totalOutput() == 24 && crafter.getItem(0).getCount() == 1,
                    "resumed output follows later player rotation: " + label);
        }
    }

    private void orientation(FrontAndTop expected, String label) {
        check(level.getBlockState(CASE).getValue(BlockStateProperties.ORIENTATION) == expected
                && level.getBlockEntity(CASE).getBlockState().getValue(BlockStateProperties.ORIENTATION) == expected,
                "world and block entity retain orientation: " + label);
    }
    private int output(Direction side) {
        var container = (Container) level.getBlockEntity(CASE.relative(side));
        int count = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++)
            if (container.getItem(slot).is(Items.OAK_PLANKS)) count += container.getItem(slot).getCount();
        return count;
    }
    private int totalOutput() { int count = 0; for (Direction side : Direction.values()) count += output(side); return count; }
    private void check(boolean passed, String label) { (passed ? checks : failures).add(label); }
    private void put(BlockPos pos, BlockState state) {
        if (!originals.containsKey(pos)) {
            if (level.getBlockEntity(pos) != null) throw new AssertionError("occupied fixture " + pos);
            originals.put(pos, level.getBlockState(pos));
        }
        level.setBlock(pos, state, 2);
    }
    private void clear() {
        for (var pos : originals.keySet()) {
            if (level.getBlockEntity(pos) instanceof Container container) container.clearContent();
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        }
    }
    private void finish(String error) {
        if (done) return; done = true;
        clear(); originals.forEach((pos, state) -> level.setBlock(pos, state, 2));
        if (!forced && level != null) level.setChunkForced(0, 0, false);
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("status", error.isEmpty() && failures.isEmpty() ? "PASS" : "FAIL",
                            "checks", checks, "failures", failures, "error", error)) + "\n");
        } catch (Exception failure) { throw new RuntimeException(failure); }
    }
}
