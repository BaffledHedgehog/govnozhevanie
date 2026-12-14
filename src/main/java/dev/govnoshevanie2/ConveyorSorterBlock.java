package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.Block;

/** A conveyor junction whose editable top item frame supplies its item-ID filter. */
public final class ConveyorSorterBlock extends TexturedBlock {
    public static final String FRAME_TAG="gv2_conveyor_sorter_filter";
    private final boolean inverted;

    public ConveyorSorterBlock(Properties properties,String model,boolean inverted){
        super(properties,model);
        this.inverted=inverted;
    }

    public boolean inverted(){return inverted;}

    @Override protected void onPlace(BlockState state,Level level,BlockPos pos,BlockState previous,boolean moved){
        super.onPlace(state,level,pos,previous,moved);
        if(!(level instanceof ServerLevel serverLevel)||previous.is(this))return;
        ensureFilterFrame(serverLevel,pos);
    }

    @Override protected void neighborChanged(BlockState state,Level level,BlockPos pos,Block neighborBlock,
                                               net.minecraft.world.level.redstone.Orientation orientation,
                                               boolean movedByPiston){
        super.neighborChanged(state,level,pos,neighborBlock,orientation,movedByPiston);
        if(level instanceof ServerLevel serverLevel)ensureFilterFrame(serverLevel,pos);
    }

    @Override protected void affectNeighborsAfterRemoval(BlockState state,ServerLevel level,BlockPos pos,boolean moved){
        super.affectNeighborsAfterRemoval(state,level,pos,moved);
        if(!isSorter(level.getBlockState(pos))){
            BlockPos framePos=pos.above();
            for(ItemFrame frame:level.getEntitiesOfClass(ItemFrame.class,new AABB(framePos))){
                if(!frame.entityTags().contains(FRAME_TAG)||frame.getDirection()!=Direction.UP
                        ||!frame.blockPosition().equals(framePos))continue;
                ItemStack filter=frame.getItem().copy();
                if(!filter.isEmpty())popResource(level,pos,filter);
                frame.discard();
            }
        }
    }

    public static void frameRemoved(ItemFrame frame,Entity.RemovalReason reason){
        if(reason==Entity.RemovalReason.UNLOADED_TO_CHUNK||!frame.entityTags().contains(FRAME_TAG)
                ||!(frame.level() instanceof ServerLevel level))return;
        BlockPos sorterPos=frame.blockPosition().below();
        BlockState state=level.getBlockState(sorterPos);
        if(isSorter(state))
            ensureFilterFrame(level,sorterPos);
    }

    private static boolean isSorter(BlockState state){
        return state.is(Content.CONVEYOR_SORTER)||state.is(Content.INVERTED_CONVEYOR_SORTER);
    }

    private static void ensureFilterFrame(ServerLevel level,BlockPos sorterPos){
        BlockPos framePos=sorterPos.above();
        for(ItemFrame frame:level.getEntitiesOfClass(ItemFrame.class,new AABB(framePos))){
            if(!frame.isRemoved()&&frame.entityTags().contains(FRAME_TAG)&&frame.getDirection()==Direction.UP
                    &&frame.blockPosition().equals(framePos))return;
        }
        ItemFrame frame=new ItemFrame(level,framePos,Direction.UP);
        if(!frame.survives())return;
        frame.addTag(FRAME_TAG);
        if(!level.addFreshEntity(frame)){
            frame.removeTag(FRAME_TAG);
            frame.discard();
        }
    }
}
