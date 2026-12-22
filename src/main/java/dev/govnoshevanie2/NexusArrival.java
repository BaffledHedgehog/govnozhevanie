package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Serial, asynchronous surface search. No synchronous chunk generation or floating landing pad. */
final class NexusArrival {
    static final int MAX_CHUNKS=12;
    private static final Set<Search> ACTIVE=Collections.newSetFromMap(new IdentityHashMap<>());
    private NexusArrival(){}
    static void initialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{for(var search:List.copyOf(ACTIVE))if(search.level.getServer()==server)search.tickRepair();});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{for(var search:List.copyOf(ACTIVE))if(search.level.getServer()==server)search.finish(null,new IllegalStateException("Server stopping"));});
    }
    static CompletableFuture<BlockPos> find(ServerLevel level,NexusProfile profile,Optional<NexusTerrainRules.Spec> terrain,BlockPos saved,boolean legacyPad){
        if(saved!=null){var chunk=level.getChunkSource().getChunkNow(saved.getX()>>4,saved.getZ()>>4);
            if(chunk!=null&&safeFloor(chunk.getBlockState(saved.below()))&&clearSpace(chunk,saved)&&clearSpace(chunk,saved.above())
                    &&chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,saved.getX()&15,saved.getZ()&15)<=saved.getY())return CompletableFuture.completedFuture(saved);}
        var center=saved!=null?saved:new BlockPos(terrain.map(NexusTerrainRules.Spec::anchorX).orElse(8),0,terrain.map(NexusTerrainRules.Spec::anchorZ).orElse(8));
        var search=new Search(level,center,profile.arrival(),legacyPad&&saved==null,terrain.isEmpty(),false);ACTIVE.add(search);search.next();return search.result;
    }
    /** Gateway returns use the exact parent portal's X/Z and recheck current terrain. */
    static CompletableFuture<BlockPos> findNear(ServerLevel level,BlockPos center){
        var search=new Search(level,center,null,false,true,false);ACTIVE.add(search);search.next();return search.result;
    }
    /** Structure travel prefers a safe room at the locate altitude, then exposed ground. */
    static CompletableFuture<BlockPos> findAt(ServerLevel level,BlockPos center){
        var search=new Search(level,center,null,false,true,true);ACTIVE.add(search);search.next();return search.result;
    }
    private static final class Search {
        final ServerLevel level;final BlockPos oldPad;final boolean ignorePad,allowRepair;
        final CompletableFuture<BlockPos> result=new CompletableFuture<>();
        final List<ChunkPos> candidates=new ArrayList<>();final Set<Long> owned=new HashSet<>();
        final int centerX,centerZ;final Integer preferredY;int index;boolean repairing;int repairIndex,repairFloor;ChunkPos repairChunk;
        Search(ServerLevel level,BlockPos center,BlockPos oldPad,boolean ignorePad,boolean allowRepair,boolean preferAltitude){
            this.level=level;this.oldPad=oldPad;this.ignorePad=ignorePad;this.allowRepair=allowRepair;
            centerX=center.getX();centerZ=center.getZ();
            preferredY=preferAltitude?center.getY():null;
            var origin=new ChunkPos(centerX>>4,centerZ>>4);candidates.add(origin);
            for(int radius=1;candidates.size()<MAX_CHUNKS;radius++)for(int z=-radius;z<=radius;z++)for(int x=-radius;x<=radius;x++)
                if(Math.max(Math.abs(x),Math.abs(z))==radius&&candidates.size()<MAX_CHUNKS)candidates.add(new ChunkPos(origin.x()+x,origin.z()+z));
        }
        void next(){
            if(result.isDone())return;
            if(index>=candidates.size()){
                if(!allowRepair){finish(null,new IllegalStateException("No safe generated Nexus surface in bounded search"));return;}
                repairChunk=candidates.get(0);load(repairChunk,true);return;
            }
            load(candidates.get(index++),false);
        }
        void load(ChunkPos pos,boolean repair){
            long key=pos.pack();
            if(!level.getForceLoadedChunks().contains(key)){level.getChunkSource().updateChunkForced(pos,true);owned.add(key);}
            level.getChunkSource().getChunkFuture(pos.x(),pos.z(),ChunkStatus.FULL,true).whenComplete((loaded,error)->level.getServer().execute(()->{
                if(result.isDone())return;
                if(error!=null){release(pos);finish(null,error);return;}
                var chunk=level.getChunkSource().getChunkNow(pos.x(),pos.z());
                if(chunk==null){release(pos);finish(null,new IllegalStateException("Nexus arrival FULL chunk unavailable"));return;}
                if(repair){beginRepair(chunk);return;}
                var landing=surface(chunk);release(pos);
                if(landing!=null)finish(landing,null);else next();
            }));
        }
        BlockPos surface(LevelChunk chunk){
            if(preferredY!=null){var local=nearAltitude(chunk);if(local!=null)return local;}
            var c=chunk.getPos();BlockPos best=null;double score=Double.POSITIVE_INFINITY;
            var pos=new BlockPos.MutableBlockPos();
            for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                int wx=c.getMinBlockX()+x,wz=c.getMinBlockZ()+z;
                int top=Math.min(level.getMaxY()-3,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)+2);
                for(int y=top;y>level.getMinY();y--){
                    pos.set(wx,y,wz);var floor=chunk.getBlockState(pos);
                    // Thin snow, grass and flowers do not obstruct a player's body.
                    // Looking at the first non-air block rejected every snowy column.
                    if(floor.isAir()||floor.is(net.minecraft.tags.BlockTags.LEAVES)||clearSpace(chunk,pos))continue;
                    if(ignorePad&&Math.abs(wx-oldPad.getX())<=2&&Math.abs(wz-oldPad.getZ())<=2&&y==oldPad.getY()-1&&floor.is(Blocks.OBSIDIAN))continue;
                    if(!safeFloor(floor)||!clearSpace(chunk,pos.above())||!clearSpace(chunk,pos.above(2)))break;
                    double distance=(wx-centerX)*(double)(wx-centerX)+(wz-centerZ)*(double)(wz-centerZ);
                    if(distance<score){score=distance;best=pos.above().immutable();}break;
                }
            }
            return best;
        }
        BlockPos nearAltitude(LevelChunk chunk){
            BlockPos best=null;double score=Double.POSITIVE_INFINITY;var at=new BlockPos.MutableBlockPos();
            int low=Math.max(level.getMinY()+1,preferredY-16),high=Math.min(level.getMaxY()-2,preferredY+16);
            for(int z=0;z<16;z++)for(int x=0;x<16;x++)for(int y=low;y<=high;y++){
                at.set(chunk.getPos().getMinBlockX()+x,y,chunk.getPos().getMinBlockZ()+z);
                double dx=at.getX()-(double)centerX,dz=at.getZ()-(double)centerZ,dy=y-(double)preferredY;
                double distance=dx*dx+dy*dy+dz*dz;if(distance>=score)continue;
                if(safeFloor(chunk.getBlockState(at.below()))&&clearSpace(chunk,at)&&clearSpace(chunk,at.above())){score=distance;best=at.immutable();}
            }
            return best;
        }
        void beginRepair(LevelChunk chunk){
            // Legacy arrivals and gateway returns in void/water get a rounded terrain outcrop.
            // Fill only empty/fluid cells; player blocks remain untouched. Entire footprint is local.
            int top=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,8,8);
            repairFloor=Math.max(level.getMinY()+20,Math.min(level.getMaxY()-6,top+8));
            repairing=true;repairIndex=0;
        }
        void tickRepair(){
            if(!repairing||result.isDone())return;
            var chunk=level.getChunkSource().getChunkNow(repairChunk.x(),repairChunk.z());
            if(chunk==null){finish(null,new IllegalStateException("Nexus terrain repair chunk unloaded"));return;}
            int end=Math.min(15*15*13,repairIndex+768);var pos=new BlockPos.MutableBlockPos();
            for(;repairIndex<end;repairIndex++){
                int dx=repairIndex%15-7,dz=(repairIndex/15)%15-7,dy=repairIndex/(15*15)-6;
                if(dx*dx+dz*dz+dy*dy*1.35>49)continue;
                pos.set(repairChunk.getMiddleBlockX()+dx,repairFloor-6+dy,repairChunk.getMiddleBlockZ()+dz);
                var old=chunk.getBlockState(pos);
                if(old.isAir()||old.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)level.setBlock(pos,Blocks.STONE.defaultBlockState(),2);
            }
            if(repairIndex==15*15*13){repairing=false;var landing=surface(chunk);finish(landing,landing==null?new IllegalStateException("No safe Nexus surface in bounded search"):null);}
        }
        void release(ChunkPos pos){if(owned.remove(pos.pack()))level.getChunkSource().updateChunkForced(pos,false);}
        void finish(BlockPos landing,Throwable error){
            if(result.isDone())return;
            for(long packed:List.copyOf(owned))release(ChunkPos.unpack(packed));ACTIVE.remove(this);
            if(error==null)result.complete(landing);else result.completeExceptionally(error);
        }
    }
    private static boolean safeFloor(BlockState state){
        if(!state.getFluidState().isEmpty()||EntityTypes.PLAYER.isBlockDangerous(state)||state.is(Blocks.MAGMA_BLOCK)||state.is(Blocks.POWDER_SNOW)
                ||state.is(Blocks.END_PORTAL)||state.is(Blocks.END_GATEWAY)||state.is(Blocks.END_PORTAL_FRAME)||state.is(Content.NEXUS_PORTAL_FRAME))return false;
        var empty=net.minecraft.world.level.EmptyBlockGetter.INSTANCE;
        if(state.isCollisionShapeFullBlock(empty,BlockPos.ZERO))return true;
        var shape=state.getCollisionShape(empty,BlockPos.ZERO);
        if(shape.isEmpty())return false;
        double top=shape.max(net.minecraft.core.Direction.Axis.Y);
        // Mud, farmland and bottom slabs safely support a player despite not being
        // full cubes. Require a solid horizontal patch under the entire footprint;
        // narrow fences and the empty half of stairs are not landing surfaces.
        if(top<.5||top>1)return false;
        var feet=net.minecraft.world.phys.shapes.Shapes.box(.2,top-1e-5,.2,.8,top,.8);
        return !net.minecraft.world.phys.shapes.Shapes.joinIsNotEmpty(feet,shape,net.minecraft.world.phys.shapes.BooleanOp.ONLY_FIRST);
    }
    private static boolean clearSpace(net.minecraft.world.level.BlockGetter blocks,BlockPos pos){
        var state=blocks.getBlockState(pos);
        return state.getFluidState().isEmpty()&&!EntityTypes.PLAYER.isBlockDangerous(state)
            &&!state.is(Blocks.END_PORTAL)&&!state.is(Blocks.END_GATEWAY)
            &&state.getCollisionShape(blocks,pos).isEmpty();
    }
}
