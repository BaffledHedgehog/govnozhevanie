package dev.govnoshevanie2;

import eu.pb4.polymer.blocks.api.PolymerBlockModel;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.EnumMap;

/** Functional machine: one persistent data BE, vanilla scheduled wakeups, no display entities. */
public final class LivingDrillBlock extends TexturedBlock implements EntityBlock {
    private final EnumMap<Direction, BlockState> models = new EnumMap<>(Direction.class);
    public LivingDrillBlock(Properties properties) {
        super(properties, "living_drill");
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        models.put(Direction.NORTH, super.getPolymerBlockState(defaultBlockState(), null));
        for (var direction : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            int rotation = switch (direction) { case EAST -> 90; case SOUTH -> 180; default -> 270; };
            models.put(direction, allocateModel(PolymerBlockModel.of(Govnoshevanie2.id("block/living_drill"), 0, rotation)));
        }
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(BlockStateProperties.HORIZONTAL_FACING);
    }
    @Override public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        return models.get(state.getValue(BlockStateProperties.HORIZONTAL_FACING));
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (!(context.getLevel() instanceof ServerLevel level)) return null;
        var status = OrePatch.placement(level, context.getClickedPos().below());
        if (status != OrePatch.Status.READY) {
            if (context.getPlayer() != null) context.getPlayer().sendOverlayMessage(Component.translatable(
                    status == OrePatch.Status.UNLOADED ? "block.govnoshevanie2.living_drill.unloaded"
                            : "block.govnoshevanie2.living_drill.requires_patch"));
            return null;
        }
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new LivingDrillBlockEntity(pos, state); }
    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean moved) {
        super.onPlace(state, level, pos, previous, moved);
        if (!previous.is(this) && level instanceof ServerLevel server) server.scheduleTick(pos, this, 1);
    }
    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof LivingDrillBlockEntity drill) drill.wake(level);
    }
}
