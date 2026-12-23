package dev.govnoshevanie2;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Native grounded teleports, preflighted entirely against resident chunks. */
final class NexusTeleports {
    static final int MAX_PENDING=32,MAX_ACTIVE=2,TIMEOUT_TICKS=600;
    private static final Map<MinecraftServer,State> STATES=new IdentityHashMap<>();
    private static TicketType ticket;
    private NexusTeleports() {}

    static void initialize(){
        ticket=Registry.register(BuiltInRegistries.TICKET_TYPE,Govnoshevanie2.id("nexus_teleport"),new TicketType(TIMEOUT_TICKS,TicketType.FLAG_LOADING));
        ServerTickEvents.END_SERVER_TICK.register(server->{var state=STATES.get(server);if(state!=null)state.tick();});
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{var state=STATES.get(server);if(state!=null)state.cancel(handler.player);});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{var state=STATES.remove(server);if(state!=null)state.close();});
    }

    /** True means moved or queued; duplicate activations retain the first chosen endpoint. */
    static boolean request(ServerLevel level,LivingEntity entity,Vec3 requested){
        var server=level.getServer();
        if(!server.isSameThread()||!valid(level,entity)||!finite(requested)||ticket==null)return false;
        var state=STATES.computeIfAbsent(server,State::new);
        if(state.pending.containsKey(entity))return true;
        Vec3 at=level.getWorldBorder().clampVec3ToBound(requested);
        boolean far=Math.pow(at.x-entity.getX(),2)+Math.pow(at.z-entity.getZ(),2)>32*32;
        if(!far&&grounded(level,entity,at))return true;
        var region=region(entity,at,3);
        if(region.isEmpty()||!far&&resident(level,region(entity,at,1))||state.pending.size()>=MAX_PENDING)return false;
        var pending=new Request(level,entity,at,region,server.getTickCount());
        state.pending.put(entity,pending);state.waiting.addLast(pending);return true;
    }
    private static boolean finite(Vec3 at){return Double.isFinite(at.x)&&Double.isFinite(at.y)&&Double.isFinite(at.z);}
    private static boolean valid(ServerLevel level,LivingEntity entity){return !entity.isRemoved()&&entity.isAlive()&&entity.level()==level&&(!(entity instanceof ServerPlayer player)||!player.hasDisconnected());}
    private static List<ChunkPos> region(LivingEntity entity,Vec3 at,double padding){
        var box=entity.getBoundingBox().move(at.subtract(entity.position())).inflate(padding,0,padding);
        int x0=BlockPos.containing(box.minX,0,box.minZ).getX()>>4,x1=BlockPos.containing(box.maxX,0,box.maxZ).getX()>>4;
        int z0=BlockPos.containing(box.minX,0,box.minZ).getZ()>>4,z1=BlockPos.containing(box.maxX,0,box.maxZ).getZ()>>4;
        if(x1-x0>2||z1-z0>2)return List.of();var result=new ArrayList<ChunkPos>();
        for(int x=x0;x<=x1;x++)for(int z=z0;z<=z1;z++)result.add(new ChunkPos(x,z));return List.copyOf(result);
    }
    private static boolean resident(ServerLevel level,List<ChunkPos> chunks){for(var pos:chunks)if(level.getChunkSource().getChunkNow(pos.x(),pos.z())==null)return false;return true;}
    private record LeaseKey(ServerLevel level,ChunkPos pos){}
    private static final class Lease {int users=1;final CompletableFuture<?> future;Lease(CompletableFuture<?> future){this.future=future;}}
    private static final class Request {
        final ServerLevel level;final LivingEntity entity;final Vec3 at;final List<ChunkPos> region;final int created;
        final List<LeaseKey> owned=new ArrayList<>();boolean started;
        Request(ServerLevel level,LivingEntity entity,Vec3 at,List<ChunkPos> region,int created){this.level=level;this.entity=entity;this.at=at;this.region=region;this.created=created;}
    }
    private static final class State {
        final MinecraftServer server;final Map<LivingEntity,Request> pending=new IdentityHashMap<>();
        final ArrayDeque<Request> waiting=new ArrayDeque<>();final Map<LeaseKey,Lease> leases=new HashMap<>();int active;
        State(MinecraftServer server){this.server=server;}
        void tick(){
            for(var request:List.copyOf(pending.values())){
                if(!valid(request.level,request.entity)||server.getTickCount()-request.created>=TIMEOUT_TICKS){finish(request);continue;}
                if(!request.started)continue;
                boolean ready=true,failed=false;
                for(var key:request.owned){var future=leases.get(key).future;ready&=future.isDone();failed|=future.isCompletedExceptionally()||future.isCancelled();}
                if(failed){finish(request);continue;}
                // FULL completion can precede publication; keep tickets and await resident LevelChunks.
                if(ready&&resident(request.level,request.region)){try{land(request);}finally{finish(request);}}
            }
            while(active<MAX_ACTIVE&&!waiting.isEmpty()){
                var request=waiting.removeFirst();if(!pending.containsKey(request.entity))continue;
                request.started=true;active++;
                try{for(var pos:request.region){var key=new LeaseKey(request.level,pos);var lease=leases.get(key);
                    if(lease==null){try{lease=new Lease(request.level.getChunkSource().addTicketAndLoadWithRadius(ticket,pos,0));}catch(RuntimeException failure){request.level.getChunkSource().removeTicketWithRadius(ticket,pos,0);throw failure;}leases.put(key,lease);}else lease.users++;
                    request.owned.add(key);
                }}catch(RuntimeException failure){finish(request);}
            }
        }
        void cancel(LivingEntity entity){var request=pending.get(entity);if(request!=null)finish(request);}
        void finish(Request request){
            if(pending.remove(request.entity)!=request)return;waiting.remove(request);if(request.started)active--;
            for(var key:request.owned){var lease=leases.get(key);if(lease!=null&&--lease.users==0){leases.remove(key);key.level.getChunkSource().removeTicketWithRadius(ticket,key.pos,0);if(!lease.future.isDone())lease.future.cancel(false);}}
            request.owned.clear();
        }
        void close(){for(var request:List.copyOf(pending.values()))finish(request);}
    }
    private static boolean land(Request request){
        var level=request.level;var entity=request.entity;var at=request.at;
        var chunk=level.getChunkSource().getChunkNow(BlockPos.containing(at).getX()>>4,BlockPos.containing(at).getZ()>>4);
        int surface=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,BlockPos.containing(at).getX()&15,BlockPos.containing(at).getZ()&15);
        if(at.y>surface&&grounded(level,entity,at))return true;
        for(int[] offset:new int[][]{{0,0},{2,0},{-2,0},{0,2},{0,-2}}){
            double x=at.x+offset[0],z=at.z+offset[1];var pos=BlockPos.containing(x,0,z);var c=new ChunkPos(pos.getX()>>4,pos.getZ()>>4);
            if(!request.region.contains(c))continue;var column=level.getChunkSource().getChunkNow(c.x(),c.z());if(column==null)continue;
            int top=column.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,pos.getX()&15,pos.getZ()&15);
            if(grounded(level,entity,new Vec3(x,Math.min(level.getMaxY()-entity.getBbHeight(),top+2),z)))return true;
        }
        return false;
    }
    static int pendingCount(MinecraftServer server){var state=STATES.get(server);return state==null?0:state.pending.size();}
    static int ownedChunks(MinecraftServer server){var state=STATES.get(server);return state==null?0:state.leases.size();}
    static Vec3 pendingDestination(LivingEntity entity){var state=entity.level() instanceof ServerLevel level?STATES.get(level.getServer()):null;var request=state==null?null:state.pending.get(entity);return request==null?null:request.at;}


    static boolean grounded(ServerLevel level, LivingEntity entity, Vec3 requested) {
        if (entity.isRemoved() || entity.level() != level || !Double.isFinite(requested.x)
                || !Double.isFinite(requested.y) || !Double.isFinite(requested.z)) return false;
        Vec3 at = level.getWorldBorder().clampVec3ToBound(requested);
        // Avoid unbounded downward scans for saved effects with very large offsets.
        double startY = Math.min(at.y, level.getMaxY() - entity.getBbHeight());
        var cursor = BlockPos.containing(at.x, startY, at.z).mutable();
        if (!level.hasChunkAt(cursor)) return false;
        var view = new LoadedCollisionView(level);
        double landingY = startY;
        while (cursor.getY() > level.getMinY()) {
            cursor.move(Direction.DOWN);
            var support = view.getBlockState(cursor);
            if (support.is(BlockTags.ENTITIES_CAN_TELEPORT_TO)) {
                if (unsafe(support)) return false;
                var landing = new Vec3(at.x, landingY, at.z);
                var box = entity.getBoundingBox().move(landing.subtract(entity.position()));
                if (!level.getWorldBorder().isWithinBounds(box) || !LoadedCollisionView.isClear(level, entity, box)) return false;
                for(var occupied:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY,box.minZ),BlockPos.containing(Math.nextDown(box.maxX),Math.nextDown(box.maxY),Math.nextDown(box.maxZ))))
                    if(unsafe(view.getBlockState(occupied)))return false;
                // In 26.3 this predicate rejects blocks; canOcclude() rejects normal ground.
                // Preflight covered the final footprint, including native collision/liquid queries.
                return entity.randomTeleport(at.x, startY, at.z, true, NexusTeleports::unsafe);
            }
            landingY--;
        }
        return false;
    }

    private static boolean unsafe(BlockState state) {
        return !state.getFluidState().isEmpty() || net.minecraft.world.entity.EntityTypes.PLAYER.isBlockDangerous(state) || state.is(BlockTags.CAMPFIRES) || state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY) || state.is(BlockTags.FIRE) || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.POWDER_SNOW);
    }
}
