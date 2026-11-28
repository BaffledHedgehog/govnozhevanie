package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.DropperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

/** Internal server-side probe. Run only in a disposable, loaded test world at a clear origin. */
public final class DispenserPlacementProbe {
    private static final Direction FACING = Direction.EAST;
    private static final DefaultDispenseItemBehavior DEFAULT = new DefaultDispenseItemBehavior();

    private DispenserPlacementProbe() {}

    public static void verify(ServerLevel level, BlockPos origin) {
        BlockPos target = origin.relative(FACING);
        BlockPos support = target.below();
        BlockPos upper = target.above();
        if (!level.hasChunksAt(origin, upper)) throw new IllegalArgumentException("Probe area must be loaded");
        if (!level.getBlockState(origin).isAir() || !level.getBlockState(target).isAir()
                || !level.getBlockState(support).isAir() || !level.getBlockState(upper).isAir())
            throw new IllegalArgumentException("Probe area must be clear");

        try {
            BlockState dispenser = Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, FACING);
            BlockSource source = source(level, origin, dispenser);

            ItemStack stone = new ItemStack(Items.STONE, 2);
            DEFAULT.dispense(source, stone);
            require(level.getBlockState(target).is(Blocks.STONE) && stone.getCount() == 1,
                    "stone placement should place one and consume exactly one");

            level.setBlock(target, Blocks.BEDROCK.defaultBlockState(), 3);
            ItemStack blocked = new ItemStack(Items.OAK_SLAB);
            DEFAULT.dispense(source, blocked);
            require(level.getBlockState(target).is(Blocks.BEDROCK) && blocked.isEmpty()
                            && hasEjected(level, origin, Items.OAK_SLAB),
                    "blocked placement should use ordinary eject fallback");
            clearEjected(level, origin);

            level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(support, Blocks.STONE.defaultBlockState(), 3);
            ItemStack door = new ItemStack(Items.OAK_DOOR);
            DEFAULT.dispense(source, door);
            require(level.getBlockState(target).is(Blocks.OAK_DOOR)
                            && level.getBlockState(upper).is(Blocks.OAK_DOOR)
                            && door.isEmpty(), "door placement should create both halves");

            level.setBlock(upper, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(target, Blocks.WATER.defaultBlockState(), 3);
            ItemStack slab = new ItemStack(Items.OAK_SLAB);
            DEFAULT.dispense(source, slab);
            require(level.getBlockState(target).is(Blocks.OAK_SLAB)
                            && level.getBlockState(target).getValue(BlockStateProperties.WATERLOGGED)
                            && slab.isEmpty(), "slab should preserve native waterlogging behavior");

            level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
            ItemStack drill = new ItemStack(Content.LIVING_DRILL_ITEM);
            DEFAULT.dispense(source, drill);
            require(level.getBlockState(target).is(Content.LIVING_DRILL)
                            && level.getBlockState(target).getValue(BlockStateProperties.HORIZONTAL_FACING) == FACING.getOpposite()
                            && drill.isEmpty(), "custom living drill should place facing away from dispenser");

            level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
            ItemStack scaffolding = new ItemStack(Items.SCAFFOLDING);
            DEFAULT.dispense(source, scaffolding);
            require(level.getBlockState(target).is(Blocks.SCAFFOLDING) && scaffolding.isEmpty()
                            && !hasEjected(level, origin, Items.SCAFFOLDING),
                    "supported scaffolding should place through native null-player context");
            clearEjected(level, origin);

            // A dropper uses the same vanilla fallback behavior class but must never place blocks.
            level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
            BlockState dropper = Blocks.DROPPER.defaultBlockState().setValue(DispenserBlock.FACING, FACING);
            DEFAULT.dispense(source(level, origin, dropper), new ItemStack(Items.STONE));
            require(level.getBlockState(target).isAir() && hasEjected(level, origin, Items.STONE),
                    "dropper should retain ordinary item ejection");

            verifyVerticalLivingDrill(level, origin.above(4));
        } finally {
            clearEjected(level, origin);
            level.setBlock(origin, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(support, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(upper, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    private static void verifyVerticalLivingDrill(ServerLevel level, BlockPos dispenserPos) {
        BlockPos target = dispenserPos.above();
        if (!level.hasChunksAt(dispenserPos, target) || !level.getBlockState(dispenserPos).isAir()
                || !level.getBlockState(target).isAir())
            throw new IllegalArgumentException("Vertical probe area must be clear and loaded");
        try {
            BlockState dispenser = Blocks.DISPENSER.defaultBlockState()
                    .setValue(DispenserBlock.FACING, Direction.UP);
            ItemStack drill = new ItemStack(Content.LIVING_DRILL_ITEM);
            DEFAULT.dispense(source(level, dispenserPos, dispenser), drill);
            require(level.getBlockState(target).is(Content.LIVING_DRILL)
                            && level.getBlockState(target).getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.SOUTH
                            && drill.isEmpty(),
                    "vertical dispenser context should produce a valid horizontal living drill facing");
        } finally {
            level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    private static BlockSource source(ServerLevel level, BlockPos pos, BlockState state) {
        return new BlockSource(level, pos, state, state.is(Blocks.DROPPER)
                ? new DropperBlockEntity(pos, state) : new DispenserBlockEntity(pos, state));
    }

    private static boolean hasEjected(ServerLevel level, BlockPos origin, net.minecraft.world.item.Item item) {
        AABB box = new AABB(origin).inflate(2.0);
        return !level.getEntitiesOfClass(ItemEntity.class, box, entity -> entity.getItem().is(item)).isEmpty();
    }

    private static void clearEjected(ServerLevel level, BlockPos origin) {
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, new AABB(origin).inflate(2.0))) entity.discard();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
