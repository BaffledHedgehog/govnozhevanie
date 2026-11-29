package dev.govnoshevanie2;

import eu.pb4.polymer.blocks.api.PolymerBlockModel;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.Block;
import java.util.EnumMap;

/** Native full cube, six orientations, no block/display entity. */
public final class ConveyorBlock extends TexturedBlock {
    private final EnumMap<Direction,BlockState> models=new EnumMap<>(Direction.class);
    public ConveyorBlock(Properties properties){
        super(properties,"mechanical_conveyor");
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.FACING,Direction.NORTH));
        models.put(Direction.NORTH,super.getPolymerBlockState(defaultBlockState(),null));
        for(var direction:Direction.values())if(direction!=Direction.NORTH){
            int x=direction==Direction.UP?270:direction==Direction.DOWN?90:0;
            int y=switch(direction){case EAST->90;case SOUTH->180;case WEST->270;default->0;};
            models.put(direction,allocateModel(PolymerBlockModel.of(Govnoshevanie2.id("block/mechanical_conveyor"),x,y)));
        }
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){super.createBlockStateDefinition(builder);builder.add(BlockStateProperties.FACING);}
    @Override public BlockState getStateForPlacement(BlockPlaceContext context){return defaultBlockState().setValue(BlockStateProperties.FACING,context.getNearestLookingDirection().getOpposite());}
    @Override public BlockState getPolymerBlockState(BlockState state,PacketContext context){return models.get(state.getValue(BlockStateProperties.FACING));}
}
