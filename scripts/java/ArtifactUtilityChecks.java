package dev.govnoshevanie2;

/** Small launch-time helper for the native artifact utility arithmetic. */
public final class ArtifactUtilityChecks {
    public static void main(String[] args) {
        require(ArtifactUtility.chestRolls(4,2.3,0.4f)==6,"whole chest rolls");
        require(ArtifactUtility.chestRolls(4,2.3,0.2f)==7,"fractional chest roll success");
        require(ArtifactUtility.chestRolls(4,0.3,0.4f)==4,"fractional chest roll failure");
        require(ArtifactUtility.chestRolls(4,0.3,0.2f)==5,"fractional chest roll success only");
        require(ArtifactUtility.chestRolls(Integer.MAX_VALUE-1,4,0)==Integer.MAX_VALUE,"chest roll overflow safety");
        require(ArtifactUtility.chestRolls(4,Double.NaN,0)==4,"nonfinite bonus ignored");
        require(ArtifactPassives.veinCount(60000,0)==60000,"60000 chain stat means60000 additional blocks");
        require(ArtifactPassives.veinCount(60000.25,.2)==60001&&ArtifactPassives.veinCount(60000.25,.3)==60000,"chain fractional bonus is one stochastic additional block");
        require(ArtifactPassives.veinCount(3_000_000_000d,.5)==3_000_000_000L,"chain count has no int or radius-eight cap");
        require(ArtifactPassives.veinCount(0,0)==0&&ArtifactPassives.veinCount(Double.NaN,0)==0,"empty/nonfinite-negative chain count ignored");
    }

    private static boolean listening;
    private static net.minecraft.server.level.ServerPlayer miningActor;
    private static net.minecraft.core.BlockPos miningCenter,protectedBlock;
    private static net.minecraft.world.level.block.Block miningBlock;
    private static long nativeBreaks,lastDistance;
    private static boolean orderBroken;
    private static int denied;
    private static java.util.Set<net.minecraft.core.BlockPos> boundaryAllowed;

    static void chainMining(net.minecraft.server.level.ServerPlayer actor,net.minecraft.world.item.ItemStack artifact,
            java.util.function.BiConsumer<Boolean,String> check,java.util.Map<String,Object> metrics){
        var level=actor.level();var previousPos=actor.position();var previousHand=actor.getMainHandItem();
        var chunks=new java.util.ArrayList<net.minecraft.world.level.ChunkPos>();
        var wasForced=new java.util.HashSet<Long>();
        int bottom=level.getMaxY()-64,size=48;var states=new net.minecraft.world.level.block.state.BlockState[size*size*size];
        boolean captured=false;
        if(!listening){listening=true;
            net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.register((world,player,pos,state,block)->{
                if(player==miningActor&&(pos.equals(protectedBlock)||boundaryAllowed!=null&&!boundaryAllowed.contains(pos))){denied++;return false;}return true;
            });
            net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register((world,player,pos,state,block)->{
                if(player!=miningActor||!state.is(miningBlock))return;
                long distance=(long)pos.distSqr(miningCenter);
                if(nativeBreaks>0&&distance<lastDistance)orderBroken=true;
                lastDistance=distance;nativeBreaks++;
            });
        }
        try{
            for(int z=0;z<3;z++)for(int x=0;x<3;x++){
                var chunk=new net.minecraft.world.level.ChunkPos(x,z);chunks.add(chunk);
                if(level.getForceLoadedChunks().contains(chunk.pack()))wasForced.add(chunk.pack());else level.setChunkForced(x,z,true);
                var loaded=level.getChunk(x,z);
                check.accept(loaded.getBlockEntities().keySet().stream().noneMatch(pos->pos.getY()>=bottom&&pos.getY()<bottom+size),"large chain fixture preserves all existing block entities");
            }
            int index=0;
            for(int y=0;y<size;y++)for(int z=0;z<size;z++)for(int x=0;x<size;x++)states[index++]=level.getBlockState(new net.minecraft.core.BlockPos(x,bottom+y,z));
            captured=true;
            for(int y=0;y<size;y++)for(int z=0;z<size;z++)for(int x=0;x<size;x++)level.setBlock(new net.minecraft.core.BlockPos(x,bottom+y,z),net.minecraft.world.level.block.Blocks.STAINED_GLASS.pick(net.minecraft.world.item.DyeColor.BROWN).defaultBlockState(),18);
            miningActor=actor;miningCenter=new net.minecraft.core.BlockPos(24,bottom+24,24);protectedBlock=miningCenter.offset(1,0,0);miningBlock=net.minecraft.world.level.block.Blocks.STAINED_GLASS.pick(net.minecraft.world.item.DyeColor.BROWN);
            nativeBreaks=0;lastDistance=0;orderBroken=false;denied=0;
            actor.setPos(miningCenter.getX()+.5,miningCenter.getY(),miningCenter.getZ()+.5);actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
            ArtifactPassives.refresh(actor,java.util.List.of(),false);ArtifactPassives.refresh(actor,java.util.List.of(artifact),true);
            check.accept(ArtifactPassives.value(actor,"vein_blocks")==60000,"actual native chain attribute is exactly60000");
            int loadedBefore=level.getChunkSource().getLoadedChunksCount();
            check.accept(actor.gameMode.destroyBlock(miningCenter)&&nativeBreaks==1,"native original glass break queues one additional60000-block job");
            // The cooperative wave can outlive movement and native inventory stack replacement.
            actor.setPos(actor.getX()+32,actor.getY(),actor.getZ());
            int slices=0,maxPerSlice=0;boolean bounded=true;
            while(ArtifactPassives.veinPending(actor)&&slices++<5000){
                long before=nativeBreaks;ArtifactPassives.tick(actor);int broken=(int)(nativeBreaks-before);maxPerSlice=Math.max(maxPerSlice,broken);
                bounded&=broken<=32;
            }
            check.accept(!ArtifactPassives.veinPending(actor)&&nativeBreaks==60001,"native completed job breaks exactly60000 extra blocks, with no fixed radius or block-count truncation: actual="+nativeBreaks+" slices="+slices);
            check.accept(bounded&&maxPerSlice==32&&!orderBroken,"native chain expands in nondecreasing spherical distance and reaches32-block batches without exceeding32");
            check.accept(denied>0&&level.getBlockState(protectedBlock).is(miningBlock),"native permission callback denies protected extra without decrementing requested successful count");
            long broken=0,maxBroken=0,minRemaining=Long.MAX_VALUE;boolean nativeStates=true;
            for(int y=0;y<size;y++)for(int z=0;z<size;z++)for(int x=0;x<size;x++){
                var pos=new net.minecraft.core.BlockPos(x,bottom+y,z);long distance=(long)pos.distSqr(miningCenter);var state=level.getBlockState(pos);
                if(state.isAir()){broken++;maxBroken=Math.max(maxBroken,distance);}else{
                    nativeStates&=state.is(miningBlock);
                    if(!pos.equals(protectedBlock))minRemaining=Math.min(minRemaining,distance);
                }
            }
            check.accept(nativeStates&&broken==60001&&maxBroken<=minRemaining,"actual world destruction forms nearest spherical region rather than a path/cube: broken="+broken+" max="+maxBroken+" next="+minRemaining);
            check.accept(level.getChunkSource().getLoadedChunksCount()==loadedBefore,"large native chain loads no additional chunks");
            long done=nativeBreaks;for(int i=0;i<8;i++)ArtifactPassives.tick(actor);check.accept(nativeBreaks==done,"completed native chain cannot keep mining after requested count");
            metrics.put("chain_60000",java.util.Map.of("extra_blocks",nativeBreaks-1,"private_tick_slices",slices,"max_blocks_per_slice",maxPerSlice,"protected_denials",denied,"max_broken_distance_squared",maxBroken,"min_remaining_distance_squared",minRemaining,"chunk_count",loadedBefore));
            boundaryAndCancel(actor,check);
        }finally{
            miningActor=null;protectedBlock=null;boundaryAllowed=null;ArtifactPassives.refresh(actor,java.util.List.of(),false);
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));ArtifactPassives.tick(actor);
            if(captured){int index=0;for(int y=0;y<size;y++)for(int z=0;z<size;z++)for(int x=0;x<size;x++)level.setBlock(new net.minecraft.core.BlockPos(x,bottom+y,z),states[index++],18);}
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,previousHand);actor.setPos(previousPos);
            for(var chunk:chunks)if(!wasForced.contains(chunk.pack()))level.setChunkForced(chunk.x(),chunk.z(),false);
        }
    }

    private static void boundaryAndCancel(net.minecraft.server.level.ServerPlayer actor,java.util.function.BiConsumer<Boolean,String> check){
        var level=actor.level();int edge=1;
        while(edge<64&&level.getChunkSource().getChunkNow(edge+1,1)!=null)edge++;
        check.accept(edge<64,"bounded native fixture finds unloaded neighbor without loading a chunk");
        var center=new net.minecraft.core.BlockPos(edge*16+14,level.getMaxY()-2,24);var second=center.offset(-1,0,0);var outside=center.offset(2,0,0);
        check.accept(level.getBlockEntity(center)==null&&level.getBlockEntity(second)==null,"loaded-boundary fixture preserves existing block entities");
        var firstState=level.getBlockState(center);var secondState=level.getBlockState(second);
        try{
            miningCenter=center;miningBlock=net.minecraft.world.level.block.Blocks.STAINED_GLASS.pick(net.minecraft.world.item.DyeColor.YELLOW);protectedBlock=null;boundaryAllowed=java.util.Set.of(center,second);
            nativeBreaks=0;lastDistance=0;orderBroken=false;
            level.setBlock(center,miningBlock.defaultBlockState(),18);level.setBlock(second,miningBlock.defaultBlockState(),18);
            actor.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
            check.accept(actor.gameMode.destroyBlock(center),"native loaded-edge original break queues oversized scan");
            for(int i=0;i<5000&&ArtifactPassives.veinPending(actor);i++)ArtifactPassives.tick(actor);
            check.accept(!ArtifactPassives.veinPending(actor)&&nativeBreaks==2&&level.getBlockState(second).isAir(),"oversized native job terminates after available matching loaded blocks are exhausted");
            check.accept(level.getChunkSource().getChunkNow(outside.getX()>>4,outside.getZ()>>4)==null,"spherical frontier never loads its unloaded boundary chunk");
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));
            level.setBlock(center,miningBlock.defaultBlockState(),18);level.setBlock(second,miningBlock.defaultBlockState(),18);
            nativeBreaks=0;lastDistance=0;orderBroken=false;
            check.accept(actor.gameMode.destroyBlock(center),"equivalent-tool original break succeeds");
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,actor.getMainHandItem().copy());
            for(int i=0;i<5000&&ArtifactPassives.veinPending(actor);i++)ArtifactPassives.tick(actor);
            check.accept(nativeBreaks==2&&level.getBlockState(second).isAir(),"equal native stack replacement retains queued wave");
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
            nativeBreaks=0;lastDistance=0;orderBroken=false;
            level.setBlock(center,miningBlock.defaultBlockState(),18);level.setBlock(second,miningBlock.defaultBlockState(),18);
            check.accept(actor.gameMode.destroyBlock(center),"native hand-change original break succeeds");
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));ArtifactPassives.tick(actor);
            check.accept(!ArtifactPassives.veinPending(actor)&&nativeBreaks==1&&level.getBlockState(second).is(miningBlock),"changing bare hand before a queued spherical job cancels every extra break");
        }finally{
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));ArtifactPassives.tick(actor);
            boundaryAllowed=null;level.setBlock(center,firstState,18);level.setBlock(second,secondState,18);
        }
    }

    private static void require(boolean condition,String check) {
        if(!condition)throw new AssertionError(check);
    }
}
