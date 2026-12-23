package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import java.util.*;

/** Local, loaded-only placement of new ground mobs, after their final size is known. */
public final class NexusMobLanding {
    private static final double EPS=1e-6;
    private record Pending(Entity root,long expires){}
    private static final Map<ServerLevel,ArrayDeque<Pending>> PENDING=new IdentityHashMap<>();
    private static final Set<Entity> DEFERRED=Collections.newSetFromMap(new IdentityHashMap<>());
    private NexusMobLanding(){}
    public static boolean accepts(net.minecraft.world.entity.EntitySpawnReason reason){
        return switch(reason){
            case NATURAL,CHUNK_GENERATION,SPAWNER,TRIAL_SPAWNER,STRUCTURE,PATROL,EVENT,REINFORCEMENT,JOCKEY->true;
            default->false;
        };
    }
    static void initialize(){
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_LEVEL_TICK.register(NexusMobLanding::tick);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents.UNLOAD.register((server,level)->clear(level,false));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server->{
            for(var level:List.copyOf(PENDING.keySet()))if(level.getServer()==server)clear(level,true);
        });
    }
    private static void clear(ServerLevel level,boolean publish){
        var queue=PENDING.remove(level);if(queue==null)return;
        for(var pending:queue){
            var root=pending.root();DEFERRED.remove(root);
            if(publish&&!root.isRemoved()&&loadedFootprint(level,root)&&settle(level,root)){
                for(var vehicle:root.getSelfAndPassengers().toList())for(var rider:vehicle.getPassengers())vehicle.positionRider(rider);
                if(level.tryAddFreshEntityWithPassengers(root))continue;
            }
            NexusEntitySpawning.discardGraph(root);
        }
    }
    private static boolean loadedFootprint(ServerLevel level,Entity entity){
        var body=entity.getBoundingBox();
        if((long)(Mth.floor(body.maxX-EPS)-Mth.floor(body.minX+EPS)+1)
                *(Mth.floor(body.maxZ-EPS)-Mth.floor(body.minZ+EPS)+1)>256)return false;
        for(int x=Mth.floor(body.minX-1)>>4;x<=(Mth.floor(body.maxX+1)>>4);x++)
            for(int z=Mth.floor(body.minZ-1)>>4;z<=(Mth.floor(body.maxZ+1)>>4);z++)
                if(level.getChunkSource().getChunkNow(x,z)==null)return false;
        return true;
    }
    /** The FULL chunk's post-load callback precedes publication of its live future. */
    public static boolean generated(ServerLevel level,Entity entity){
        if(entity.isPassenger()&&DEFERRED.contains(entity.getRootVehicle()))return false;
        if(!(entity instanceof Mob mob)||mob.isPassenger()||flying(mob))return true;
        if(loadedFootprint(level,mob)){
            if(settle(level,mob))return true;
            NexusEntitySpawning.discardGraph(mob);return false;
        }
        var queue=PENDING.computeIfAbsent(level,k->new ArrayDeque<>());
        if(queue.size()>=256){NexusEntitySpawning.discardGraph(mob);return false;}
        if(DEFERRED.add(mob))queue.addLast(new Pending(mob,level.getGameTime()+200));
        return false;
    }
    static void tick(ServerLevel level){
        var queue=PENDING.get(level);if(queue==null)return;
        for(int i=0,n=Math.min(16,queue.size());i<n;i++){
            var pending=queue.removeFirst();var root=pending.root();
            if(!root.isRemoved()&&!loadedFootprint(level,root)&&level.getGameTime()<pending.expires()){queue.addLast(pending);continue;}
            DEFERRED.remove(root);
            if(root.isRemoved()||!settle(level,root)){NexusEntitySpawning.discardGraph(root);continue;}
            for(var vehicle:root.getSelfAndPassengers().toList())for(var rider:vehicle.getPassengers())vehicle.positionRider(rider);
            if(!level.tryAddFreshEntityWithPassengers(root))NexusEntitySpawning.discardGraph(root);
        }
        if(queue.isEmpty())PENDING.remove(level);
    }
    static int pending(ServerLevel level){var queue=PENDING.get(level);return queue==null?0:queue.size();}
    static void cancelGenerated(ServerLevel level,Entity root){var queue=PENDING.get(level);if(queue!=null){queue.removeIf(p->p.root()==root);if(queue.isEmpty())PENDING.remove(level);}DEFERRED.remove(root);}
    static boolean flying(Mob mob){
        String id=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath();
        return mob.getMoveControl() instanceof net.minecraft.world.entity.ai.control.FlyingMoveControl
                ||Set.of("ghast","phantom","blaze","wither","ender_dragon","allay","bee","vex","happy_ghast","bat","parrot").contains(id);
    }
    /** A mounted mob belongs on its vehicle, not independently on the terrain below it. */
    public static boolean settle(ServerLevel level,Entity entity){
        if(!(entity instanceof Mob mob)||mob.isPassenger()||flying(mob))return true;
        AABB body=mob.getBoundingBox();
        int minX=Mth.floor(body.minX+EPS),maxX=Mth.floor(body.maxX-EPS);
        int minZ=Mth.floor(body.minZ+EPS),maxZ=Mth.floor(body.maxZ-EPS);
        if((long)(maxX-minX+1)*(maxZ-minZ+1)>256)return false;
        var chunks=new HashMap<Long,LevelChunk>();
        // The extra border is also required by LoadedCollisionView's collision preflight.
        for(int x=Mth.floor(body.minX-1)>>4;x<=(Mth.floor(body.maxX+1)>>4);x++)
            for(int z=Mth.floor(body.minZ-1)>>4;z<=(Mth.floor(body.maxZ+1)>>4);z++){
                var chunk=level.getChunkSource().getChunkNow(x,z);if(chunk==null)return false;
                chunks.put(ChunkPos.pack(x,z),chunk);
            }
        var view=new LoadedCollisionView(level);
        // Freshly positioned entities have not updated their native water flags yet.
        // Read actual fluid at their feet, retaining valid swimming/lava positions.
        for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++){
            var pos=new BlockPos(x,Mth.floor(body.minY+Math.min(.2,body.getYsize()*.5)),z);
            var fluid=view.getFluidState(pos);
            if(!fluid.isEmpty()&&pos.getY()+fluid.getHeight(view,pos)>body.minY+EPS)
                return LoadedCollisionView.isClear(level,mob,body);
        }
        for(int y=Math.min(Mth.floor(body.minY),level.getMaxY()-1);y>=level.getMinY();y--){
            int section=(y-level.getMinY())>>4;
            boolean empty=true;for(var chunk:chunks.values())if(!chunk.getSections()[section].hasOnlyAir()){empty=false;break;}
            if(empty){y=(Math.floorDiv(y,16)*16);continue;}
            double landing=Double.NEGATIVE_INFINITY;
            for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++){
                var pos=new BlockPos(x,y,z);var chunk=chunks.get(ChunkPos.pack(x>>4,z>>4));
                var state=chunk.getBlockState(pos);
                // Water is a valid entry surface: swimmers enter it, and other
                // ground mobs keep their native buoyancy instead of teleporting to its bed.
                var fluid=state.getFluidState();
                if(fluid.is(FluidTags.WATER)||mob.fireImmune()&&fluid.is(FluidTags.LAVA)){
                    double surface=y+fluid.getHeight(view,pos);
                    if(surface<=body.minY+EPS)landing=Math.max(landing,surface-Math.min(.2,body.getYsize()*.5));
                }
                for(var shape:state.getCollisionShape(view,pos).toAabbs()){
                    if(shape.maxX+x<=body.minX+EPS||shape.minX+x>=body.maxX-EPS
                            ||shape.maxZ+z<=body.minZ+EPS||shape.minZ+z>=body.maxZ-EPS)continue;
                    double top=y+shape.maxY;if(top<=body.minY+EPS)landing=Math.max(landing,top);
                }
            }
            if(!Double.isFinite(landing))continue;
            var placed=body.move(0,landing-body.minY,0);
            if(!LoadedCollisionView.isClear(level,mob,placed))continue;
            mob.setPos(mob.getX(),landing,mob.getZ());mob.fallDistance=0;
            return true;
        }
        return false;
    }
}
