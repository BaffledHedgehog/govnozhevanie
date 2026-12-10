package dev.govnoshevanie2;

import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Two compact Polymer models, native cube and ordinary short-range light fallback. */
public final class ElectricLampBlock extends TexturedBlock {
    public ElectricLampBlock(Properties properties) {
        super(properties.lightLevel(state -> state.getValue(BlockStateProperties.POWERED) ? 15 : 0),
                "electric_lamp", null, "electric_lamp_lit");
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.POWERED, false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        super.createBlockStateDefinition(builder); builder.add(BlockStateProperties.POWERED);
    }
    @Override public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        return super.getPolymerBlockState(state.setValue(REACTING, state.getValue(BlockStateProperties.POWERED)), context);
    }
}
