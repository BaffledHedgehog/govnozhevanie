package dev.govnoshevanie2;

import eu.pb4.polymer.blocks.api.PolymerBlockModel;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.stats.Stats;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.BlockHitResult;
import java.util.EnumMap;

public final class LinkedBarrelBlock extends TexturedBlock implements EntityBlock {
    private final EnumMap<Direction, BlockState> closed = new EnumMap<>(Direction.class);
    public LinkedBarrelBlock(Properties properties) {
        super(properties.strength(2.5f).sound(SoundType.WOOD), "linked_barrel");
        registerDefaultState(defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP).setValue(BarrelBlock.OPEN, false));
        for (Direction face : Direction.values()) {
            int x = face == Direction.UP ? 0 : face == Direction.DOWN ? 180 : 90;
            int y = switch (face) { case EAST -> 90; case SOUTH -> 180; case WEST -> 270; default -> 0; };
            closed.put(face, face == Direction.UP ? super.getPolymerBlockState(defaultBlockState(), null)
                    : allocateModel(PolymerBlockModel.of(Govnoshevanie2.id("block/linked_barrel"), x, y)));
        }
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder); builder.add(BarrelBlock.FACING, BarrelBlock.OPEN);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(BarrelBlock.FACING, context.getNearestLookingDirection().getOpposite());
    }
    @Override public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        return closed.get(state.getValue(BarrelBlock.FACING));
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new LinkedBarrelBlockEntity(pos, state); }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof LinkedBarrelBlockEntity barrel)
            LinkedBarrels.placed(player, barrel);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.getBlockEntity(pos) instanceof LinkedBarrelBlockEntity barrel && player instanceof ServerPlayer serverPlayer) {
            serverPlayer.openMenu(barrel); serverPlayer.awardStat(Stats.OPEN_BARREL); PiglinAi.angerNearbyPiglins(serverPlayer.level(), serverPlayer, true);
        }
        return InteractionResult.SUCCESS;
    }
    @Override protected boolean hasAnalogOutputSignal(BlockState state) { return true; }
    @Override protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction face) {
        return AbstractContainerMenu.getRedstoneSignalFromBlockEntity(level.getBlockEntity(pos));
    }
    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof LinkedBarrelBlockEntity barrel) barrel.recheckOpen();
    }
    @Override protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
        super.affectNeighborsAfterRemoval(state, level, pos, moved); level.updateNeighbourForOutputSignal(pos, this);
    }
}
