package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Stackable AIR placement: clears fluids, or places nothing into empty space. */
public final class AirBlockItem extends SimplePolymerItem {
    AirBlockItem(Properties properties) {
        super(properties, Items.PAPER, true);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;

        Level level = context.getLevel();
        BlockPos clickedPos = context.getClickedPos();
        BlockState clicked = level.getBlockState(clickedPos);

        // A waterlogged block remains the same block, retaining its block entity and data.
        if (clicked.hasProperty(BlockStateProperties.WATERLOGGED)
                && clicked.getValue(BlockStateProperties.WATERLOGGED)) {
            if (!mayUseAt(level, player, context.getItemInHand(), clickedPos, context.getClickedFace()))
                return InteractionResult.PASS;
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            level.setBlock(clickedPos, clicked.setValue(BlockStateProperties.WATERLOGGED, false), 3);
            consume(player, context.getHand());
            return InteractionResult.SUCCESS_SERVER;
        }

        if (isWaterOrLava(clicked))
            return clearFluid(level, player, context.getHand(), context.getItemInHand(), clickedPos,
                    context.getClickedFace());

        BlockPos adjacentPos = clickedPos.relative(context.getClickedFace());
        BlockState adjacent = level.getBlockState(adjacentPos);
        if (isWaterOrLava(adjacent))
            return clearFluid(level, player, context.getHand(), context.getItemInHand(), adjacentPos,
                    context.getClickedFace().getOpposite());

        // Empty placement uses an AIR state only as the native interaction target; no block is written.
        if (adjacent.isAir())
            return consumeEmpty(level, player, context.getHand(), context.getItemInHand(), adjacentPos,
                    context.getClickedFace());

        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        Vec3 start = player.getEyePosition();
        Vec3 end = start.add(player.getLookAngle().scale(
                player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE)));
        BlockHitResult hit = level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.ANY, player));

        if (hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            BlockState state = level.getBlockState(pos);
            ItemStack stack = player.getItemInHand(hand);
            if (state.hasProperty(BlockStateProperties.WATERLOGGED)
                    && state.getValue(BlockStateProperties.WATERLOGGED)) {
                if (!mayUseAt(level, player, stack, pos, hit.getDirection())) return InteractionResult.PASS;
                if (level.isClientSide()) return InteractionResult.SUCCESS;
                level.setBlock(pos, state.setValue(BlockStateProperties.WATERLOGGED, false), 3);
                consume(player, hand);
                return InteractionResult.SUCCESS_SERVER;
            }
            if (isWaterOrLava(state))
                return clearFluid(level, player, hand, stack, pos, hit.getDirection());
            return InteractionResult.PASS;
        }

        // Right-clicking open space consumes one AIR item, without creating any world state.
        BlockPos emptyPos = BlockPos.containing(end);
        return consumeEmpty(level, player, hand, player.getItemInHand(hand), emptyPos,
                Direction.UP);
    }

    private static InteractionResult clearFluid(Level level, Player player, InteractionHand hand,
            ItemStack stack, BlockPos pos, Direction direction) {
        if (!mayUseAt(level, player, stack, pos, direction)) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        consume(player, hand);
        return InteractionResult.SUCCESS_SERVER;
    }

    private static InteractionResult consumeEmpty(Level level, Player player, InteractionHand hand,
            ItemStack stack, BlockPos pos, Direction direction) {
        if (!mayUseAt(level, player, stack, pos, direction)) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        consume(player, hand);
        return InteractionResult.SUCCESS_SERVER;
    }

    private static boolean mayUseAt(Level level, Player player, ItemStack stack, BlockPos pos,
            Direction direction) {
        return !player.isSpectator() && player.mayBuild()
                && level.getWorldBorder().isWithinBounds(pos)
                && player.mayUseItemAt(pos, direction, stack);
    }

    private static boolean isWaterOrLava(BlockState state) {
        return state.getBlock() instanceof LiquidBlock
                && (state.getFluidState().is(FluidTags.WATER) || state.getFluidState().is(FluidTags.LAVA));
    }

    private static void consume(Player player, InteractionHand hand) {
        if (!player.isCreative()) player.getItemInHand(hand).shrink(1);
    }
}
