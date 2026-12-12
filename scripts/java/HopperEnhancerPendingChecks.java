package dev.govnoshevanie2;

import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

import java.util.function.BiConsumer;

/** Reproduce a block-entity load callback nested inside the pending batch. */
final class HopperEnhancerPendingChecks {
    static void verify(ServerLevel level, BiConsumer<Boolean,String> check) {
        var first=new ObservedHopper(level,new BlockPos(8,200,8));
        var added=new ObservedHopper(level,new BlockPos(9,200,8));
        first.duringCheck=()->enqueue(added,level);
        enqueue(first,level);
        HopperEnhancers.processPending(level);
        check.accept(first.visits==1&&added.visits==0,
                "reentrant block-entity load cannot invalidate the batch or run newly queued work early");
        HopperEnhancers.processPending(level);
        check.accept(added.visits==1,"hopper queued during processing survives until the next batch");
        HopperEnhancers.processPending(level);
        check.accept(first.visits==1&&added.visits==1,"completed pending work is removed exactly once");

        var far=new BlockPos(1000000,200,1000000);
        check.accept(level.getChunkSource().getChunkNow(far.getX()>>4,far.getZ()>>4)==null,
                "retry fixture begins in an unloaded chunk");
        var retry=new ObservedHopper(level,far);
        var concurrent=new ObservedHopper(level,far.offset(1,0,0));
        ((AttachmentTarget)(Object)retry).setAttached(HopperEnhancerItem.ENHANCED,true);
        retry.duringCheck=()->enqueue(concurrent,level);
        enqueue(retry,level);
        HopperEnhancers.processPending(level);
        check.accept(retry.visits==1&&concurrent.visits==0,
                "unavailable enhanced hopper is retried once per batch without spinning");
        HopperEnhancers.processPending(level);
        check.accept(retry.visits==2&&concurrent.visits==1,
                "retrying hopper and newly loaded hopper are both retained");
        check.accept(level.getChunkSource().getChunkNow(far.getX()>>4,far.getZ()>>4)==null,
                "visual retry never loads the absent chunk");
        retry.setRemoved();
        HopperEnhancers.processPending(level);
        int visits=retry.visits;
        HopperEnhancers.processPending(level);
        check.accept(retry.visits==visits,"removed hopper leaves no persistent retry work");
    }

    private static void enqueue(HopperBlockEntity hopper,ServerLevel level) {
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.invoker().onLoad(hopper,level);
    }

    private static final class ObservedHopper extends HopperBlockEntity {
        int visits;
        Runnable duringCheck;
        ObservedHopper(ServerLevel level,BlockPos pos) {
            super(pos,Blocks.HOPPER.defaultBlockState());setLevel(level);
        }
        @Override public boolean isRemoved() {
            visits++;
            if(duringCheck!=null){var action=duringCheck;duringCheck=null;action.run();}
            return super.isRemoved();
        }
    }
}
