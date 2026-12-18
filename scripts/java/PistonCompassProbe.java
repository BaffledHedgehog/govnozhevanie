package dev.govnoshevanie2;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.*;
import net.minecraft.world.phys.*;
import java.util.*;

/** Console-only helpers for a disposable native piston fixture. Caller owns/restores its air volume. */
public final class PistonCompassProbe {
    private PistonCompassProbe() {}

    public static List<String> run(ServerLevel level, ServerPlayer player, BlockPos source) {
        List<String> checks = new ArrayList<>();
        BlockPos piston = source.west();
        var ps = Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST);
        level.setBlock(piston, ps, 2);
        level.setBlock(source, Blocks.LODESTONE.defaultBlockState(), 2);
        ItemStack existing = legacy(level, source), stored = legacy(level, source);
        ItemStack bound = new ItemStack(Items.COMPASS);
        ItemStack previous = player.getItemInHand(InteractionHand.MAIN_HAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, bound);
        try {
            // Actual CompassItem.useOn, with the normal survival one-stack path.
            Items.COMPASS.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(source), Direction.UP, source, false)));
            require(bound.has(DataComponents.CUSTOM_DATA), "native binding stores a stable identity", checks);
            level.setBlock(piston.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
            require(ps.triggerEvent(level, piston, 0, Direction.EAST.get3DDataValue()), "native lodestone push succeeds", checks);
            tick(level, player, existing); tick(level, player, bound);
            require(target(existing, source.east()) && target(bound, source.east()), "old and newly bound compasses follow the moving placeholder", checks);
            finish(level, source.east());
            tick(level, player, bound);
            require(target(bound, source.east()), "native POI delay never clears the completed target", checks);
            level.setBlock(piston.below(), Blocks.AIR.defaultBlockState(), 2);
            var extended = level.getBlockState(piston);
            require(extended.triggerEvent(level, piston, 1, Direction.EAST.get3DDataValue()), "native sticky retraction succeeds", checks);
            tick(level, player, bound);
            require(target(bound, source), "compass follows sticky retraction", checks);
            finish(level, source); finish(level, piston);
            // Repeat before the second legacy compass is ever ticked: no inventory scan or mapping cycle.
            level.setBlock(piston, ps, 2);
            level.setBlock(piston.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
            require(ps.triggerEvent(level, piston, 0, Direction.EAST.get3DDataValue()), "second native push succeeds", checks);
            finish(level, source.east());
            tick(level, player, stored);
            require(target(stored, source.east()), "stored legacy compass follows push/pull/push without a position cycle", checks);
            level.setBlock(source, Blocks.LODESTONE.defaultBlockState(), 2);
            tick(level, player, stored);
            require(target(stored, source.east()), "new lodestone at old coordinate cannot steal an existing connection", checks);
            level.setBlock(source.east(), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(source.east(), Blocks.LODESTONE.defaultBlockState(), 2);
            tick(level, player, stored);
            require(stored.get(DataComponents.LODESTONE_TRACKER).target().isEmpty(), "broken target remains disconnected after replacement", checks);
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, previous);
            for (int x = -1; x <= 3; x++) {
                level.setBlock(source.offset(x, 0, 0), Blocks.AIR.defaultBlockState(), 2);
                level.setBlock(source.offset(x, -1, 0), Blocks.AIR.defaultBlockState(), 2);
            }
        }
        return checks;
    }

    public static ItemStack legacy(ServerLevel level, BlockPos source) {
        ItemStack stack = new ItemStack(Items.COMPASS);
        stack.set(DataComponents.LODESTONE_TRACKER,
                new LodestoneTracker(Optional.of(GlobalPos.of(level.dimension(), source)), true));
        return stack;
    }
    public static void tick(ServerLevel level, ServerPlayer player, ItemStack stack) {
        stack.getItem().inventoryTick(stack, level, player, EquipmentSlot.MAINHAND);
    }
    public static boolean target(ItemStack stack, BlockPos target) {
        LodestoneTracker tracker = stack.get(DataComponents.LODESTONE_TRACKER);
        return tracker != null && tracker.target().map(GlobalPos::pos).filter(target::equals).isPresent();
    }
    private static void finish(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving) moving.finalTick();
    }
    private static void require(boolean valid, String message, List<String> checks) {
        if (!valid) throw new AssertionError(message);
        checks.add(message);
    }
}
