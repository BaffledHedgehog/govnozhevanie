package dev.govnoshevanie2;

import eu.pb4.polymer.blocks.api.PolymerBlockModel;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import java.util.EnumMap;

/** Inventory machine with eight Polymer states; its native block entity owns only two inputs. */
public final class SteelFurnaceBlock extends TexturedBlock implements EntityBlock {
    private final EnumMap<Direction, BlockState> idle = new EnumMap<>(Direction.class), lit = new EnumMap<>(Direction.class);
    public SteelFurnaceBlock(Properties properties) {
        super(properties, "steel_furnace");
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                .setValue(BlockStateProperties.LIT, false));
        for (Direction face : Direction.Plane.HORIZONTAL) {
            int rotation = switch(face) { case EAST -> 90; case SOUTH -> 180; case WEST -> 270; default -> 0; };
            idle.put(face, face == Direction.NORTH ? super.getPolymerBlockState(defaultBlockState(), null)
                    : allocateModel(PolymerBlockModel.of(Govnoshevanie2.id("block/steel_furnace"), 0, rotation)));
            lit.put(face, allocateModel(PolymerBlockModel.of(Govnoshevanie2.id("block/steel_furnace_lit"), 0, rotation)));
        }
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);builder.add(BlockStateProperties.HORIZONTAL_FACING, BlockStateProperties.LIT);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        return (state.getValue(BlockStateProperties.LIT) ? lit : idle).get(state.getValue(BlockStateProperties.HORIZONTAL_FACING));
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new SteelFurnaceBlockEntity(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide() || type != Content.STEEL_FURNACE_ENTITY ? null : (world, pos, block, entity) -> {
            if (entity instanceof SteelFurnaceBlockEntity furnace) furnace.checkPowerGap();
        };
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof SteelFurnaceBlockEntity furnace) player.openMenu(furnace);
        return InteractionResult.SUCCESS;
    }
}
