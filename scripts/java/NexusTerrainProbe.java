package dev.govnoshevanie2;

import com.google.gson.Gson;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Native FULL generation and actual bounded arrival path, serial and agent-only. */
public final class NexusTerrainProbe implements ModInitializer {
    private static final NexusTerrainRules.Family[] FAMILIES={NexusTerrainRules.Family.BAD_APPLE_ISLANDS,NexusTerrainRules.Family.BAD_APPLE_RIDGES,NexusTerrainRules.Family.SPIRAL_STAIRS,NexusTerrainRules.Family.PLANETOIDS,NexusTerrainRules.Family.MANDELBULB,NexusTerrainRules.Family.SKYGRID,NexusTerrainRules.Family.CHUNK_WORLDS,NexusTerrainRules.Family.MENGER_SPONGE};
    private final List<String> checks=new ArrayList<>();private final List<Object> timings=new ArrayList<>();
    private int index,stage,age;private long started;private boolean finished;private NexusRuntimeProbeAccess manager;
    private NexusWorlds.World world;private NexusTerrainRules.Spec spec;private CompletableFuture<BlockPos> future;private BlockPos arrival;private ChunkPos forced;
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished)return;
        try{
            if(++age>4800)throw new AssertionError("terrain check timeout "+index+"/"+stage);
            if(manager==null){var m=NexusRuntimeProbeAccess.nexus$servers().get(server);if(m==null)return;manager=(NexusRuntimeProbeAccess)(Object)m;}
            if(stage==0){
                if(index==FAMILIES.length){finish("");return;}
                long seed=0;for(;seed<1000000;seed++){var s=NexusTerrainRules.create(seed,-64,128);if(s.family()==FAMILIES[index]&&s.topology()==(index%2==0?NexusTerrainRules.Topology.MASS:NexusTerrainRules.Topology.SHELL))break;}
                var generated=NexusProfile.create(300000+index,seed,300000,0);
                var p=new NexusProfile(generated.id(),seed,300000,0,-64,128,0,NexusProfile.Geometry.ISLANDS,NexusProfile.Terrain.PROCEDURAL,2,48,12,generated.strongholdSalt(),1,64,5,6000,1,false);
                var compiled=NexusCompiler.compile(server,p,null);spec=NexusCompiler.savedTerrain(compiled.definitions()).orElseThrow();
                world=new NexusWorlds.World(p,compiled.definitions(),new NexusWorlds.Endpoint(Level.OVERWORLD,server.overworld().getRespawnData().pos()));
                manager.nexus$worlds().put(p.id(),world);var level=manager.nexus$open(world);
                var source=(NexusBiomeSource)level.getChunkSource().getGenerator().getBiomeSource();
                var encoded=NexusJson.encode(NexusBiomeSource.CODEC.codec(),source,server.registryAccess());
                var decoded=NexusJson.decode(NexusBiomeSource.CODEC.codec(),encoded,server.registryAccess());
                if(!decoded.terrain.orElseThrow().equals(spec))throw new AssertionError("phantom biome-source codec lost terrain spec");
                started=System.nanoTime();future=NexusArrival.find(level,p,Optional.of(spec),null,false);stage=1;return;
            }
            if(!future.isDone())return;
            arrival=future.join();var level=world.level;
            if(!level.getBlockState(arrival.below()).isCollisionShapeFullBlock(level,arrival.below())||!level.getBlockState(arrival).isAir()||!level.getBlockState(arrival.above()).isAir()||level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,arrival.getX(),arrival.getZ())>arrival.getY())throw new AssertionError("unsafe/underground arrival "+spec.id()+" "+arrival+" stage="+stage+" floor="+level.getBlockState(arrival.below())+" feet="+level.getBlockState(arrival)+" head="+level.getBlockState(arrival.above())+" top="+level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,arrival.getX(),arrival.getZ()));
            if(stage==1){
                timings.add(Map.of("terrain",spec.id(),"surface",arrival.toShortString(),"millis",(System.nanoTime()-started)/1000000));
                checks.add(spec.id()+": native decorated FULL terrain and exposed safe surface; biome-source codec preserves the density spec");
                forced=new ChunkPos(arrival.getX()>>4,arrival.getZ()>>4);level.setChunkForced(forced.x(),forced.z(),true);
                future=NexusArrival.find(level,world.profile,Optional.of(spec),arrival,true);stage=2;return;
            }
            if(stage==2){
                if(!future.join().equals(arrival))throw new AssertionError("saved landing changed while safe");
                // Obstruct the saved feet position; a fresh surface search must move the arrival.
                level.setBlock(arrival,Blocks.STONE.defaultBlockState(),2);level.setBlock(arrival.above(),Blocks.STONE.defaultBlockState(),2);
                future=NexusArrival.find(level,world.profile,Optional.of(spec),arrival,true);stage=3;return;
            }
            if(!level.getForceLoadedChunks().contains(forced.pack()))throw new AssertionError("arrival removed a pre-existing chunk ticket");
            checks.add(spec.id()+": saved landing revalidates after obstruction and preserves pre-existing forced tickets");
            level.setChunkForced(forced.x(),forced.z(),false);forced=null;manager.nexus$worlds().remove(world.profile.id());index++;stage=0;
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}
    });}
    private void finish(String error){
        finished=true;if(forced!=null&&world!=null)world.level.setChunkForced(forced.x(),forced.z(),false);
        if(manager!=null&&world!=null)manager.nexus$worlds().remove(world.profile.id());
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"timings",timings,"error",error)));}catch(Exception e){throw new RuntimeException(e);}
    }
}
