package dev.govnoshevanie2;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Reference-counted, transient loads. A crater waits for every chunk, never skips unloaded columns. */
final class MeteorChunks {
    private static final TicketType TICKET=Registry.register(BuiltInRegistries.TICKET_TYPE,
            Govnoshevanie2.id("meteor_flight"),new TicketType(TicketType.NO_TIMEOUT,TicketType.FLAG_LOADING));
    private static final TicketType SIMULATION=Registry.register(BuiltInRegistries.TICKET_TYPE,
            Govnoshevanie2.id("meteor_aftermath"),new TicketType(TicketType.NO_TIMEOUT,
                    TicketType.FLAG_LOADING|TicketType.FLAG_SIMULATION|TicketType.FLAG_KEEP_DIMENSION_ACTIVE));
    private static final Map<Key,Integer> OWNERS=new HashMap<>();
    private static final Set<Lease> LEASES=Collections.newSetFromMap(new IdentityHashMap<>());
    private static final ArrayDeque<Request> QUEUE=new ArrayDeque<>();
    private static int running;
    private static boolean pumping;
    static void initialize() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_LEVEL_TICK.register(level->{
            for(var lease:List.copyOf(LEASES))if(lease.level==level&&lease.releaseAt!=Long.MAX_VALUE&&level.getGameTime()>=lease.releaseAt)lease.close();
        });
    }
    private record Key(ServerLevel level,ChunkPos pos) {}
    private record Request(Lease lease,Key key) {}
    static final class Lease implements AutoCloseable {
        final List<Key> keys=new ArrayList<>();
        final CompletableFuture<Void> ready=new CompletableFuture<>();
        final ServerLevel level;final ChunkPos center;final int simulationRadius;
        long releaseAt=Long.MAX_VALUE;boolean simulating;
        int remaining; boolean closed;
        Lease(ServerLevel level,ChunkPos center,int simulationRadius){this.level=level;this.center=center;this.simulationRadius=simulationRadius;}
        void loaded(){
            if(simulationRadius>0){level.getChunkSource().addTicketWithRadius(SIMULATION,center,simulationRadius);simulating=true;}
            ready.complete(null);
        }
        void releaseAfterFluids(){releaseAt=level.getGameTime()+200;}
        @Override public void close(){
            if(closed)return;closed=true;
            LEASES.remove(this);
            if(simulating)level.getChunkSource().removeTicketWithRadius(SIMULATION,center,simulationRadius);
            for(var key:keys){
                int count=OWNERS.getOrDefault(key,1)-1;
                if(count>0)OWNERS.put(key,count);
                else {OWNERS.remove(key);key.level.getChunkSource().removeTicketWithRadius(TICKET,key.pos,0);}
            }
            ready.cancel(false);
        }
    }
    static Lease acquire(ServerLevel level,ChunkPos center,int radius){
        var lease=new Lease(level,center,radius>0?radius:0);LEASES.add(lease);
        for(int z=-radius;z<=radius;z++)for(int x=-radius;x<=radius;x++){
            var key=new Key(level,new ChunkPos(center.x()+x,center.z()+z));lease.keys.add(key);
            if(OWNERS.merge(key,1,Integer::sum)==1)level.getChunkSource().addTicketWithRadius(TICKET,key.pos,0);
            lease.remaining++;QUEUE.add(new Request(lease,key));
        }
        pump();return lease;
    }
    static void pump(){
        // Already-loaded chunks can complete inline on the server executor.
        // Drain them iteratively instead of recursively growing the stack.
        if(pumping)return;pumping=true;
        try{while(running<2&&!QUEUE.isEmpty()){
            var request=QUEUE.remove();var lease=request.lease;if(lease.closed)continue;
            running++;
            request.key.level.getChunkSource().addTicketAndLoadWithRadius(TICKET,request.key.pos,0)
                    .whenCompleteAsync((result,error)->{
                        running--;
                        if(!lease.closed){
                            if(error!=null){lease.ready.completeExceptionally(error);lease.close();}
                            else if(--lease.remaining==0)lease.loaded();
                        }
                        pump();
                    },request.key.level.getServer());
        }}finally{pumping=false;}
    }
    static int leaseCount(){return OWNERS.size();}
    static int coolingCount(){int count=0;for(var lease:LEASES)if(lease.releaseAt!=Long.MAX_VALUE)count++;return count;}
    static void clear(ServerLevel level){
        for(var lease:List.copyOf(LEASES))if(lease.level==level)lease.close();
        QUEUE.removeIf(request->request.key.level==level);
    }
}
