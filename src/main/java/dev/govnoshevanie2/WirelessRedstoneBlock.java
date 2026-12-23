package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;

/** Ordinary redstone terminals, with one shared event-driven link service and no block entities. */
public final class WirelessRedstoneBlock extends TexturedBlock {
    private final boolean receiver;

    public WirelessRedstoneBlock(Properties properties, boolean receiver) {
        super(properties, receiver ? "redstone_receiver" : "redstone_transmitter");
        this.receiver = receiver;
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.POWER, 0));
    }

    public boolean receiver() { return receiver; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(BlockStateProperties.POWER);
    }

    @Override protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block source,
                                              Orientation orientation, boolean moved) {
        if (!receiver && level instanceof ServerLevel server) server.scheduleTick(pos, this, 1);
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        WirelessRedstone.update(level, pos, receiver);
    }

    @Override protected boolean isSignalSource(BlockState state) { return receiver; }
    @Override protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return receiver ? state.getValue(BlockStateProperties.POWER) : 0;
    }
    @Override protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return getSignal(state, level, pos, direction);
    }
    @Override protected boolean hasAnalogOutputSignal(BlockState state) { return receiver; }
    @Override protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction direction) {
        return getSignal(state, level, pos, direction);
    }

    @Override protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                   Player player, InteractionHand hand, BlockHitResult hit) {
        return level instanceof ServerLevel server
                ? WirelessRedstone.use(server, pos, receiver, player, stack) : InteractionResult.SUCCESS;
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                        Player player, BlockHitResult hit) {
        return level instanceof ServerLevel server && !receiver && player.getMainHandItem().isEmpty()
                ? WirelessRedstone.use(server, pos, false, player, ItemStack.EMPTY) : InteractionResult.PASS;
    }
}
