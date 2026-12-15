package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.Level;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Diagnose the saved real-client dimension without replacing its seed or registry definitions. */
public final class NexusLocateProbe implements ModInitializer {
    final Map<String,Object> details=new LinkedHashMap<>();boolean done;int ticks;NexusServerLevel level;CompletableFuture<?> future;
    public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{try{
        level=(NexusServerLevel)NexusWorlds.restoreLevel(server,ResourceKey.create(Registries.DIMENSION,Govnoshevanie2.id("nexus/1/world")));
        var p=level.nexusProfile();var source=(NexusBiomeSource)level.getChunkSource().getGenerator().getBiomeSource();
        details.put("seed",p.seed());details.put("eye_tag",level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(StructureTags.EYE_OF_ENDER_LOCATED).stream().map(h->h.unwrapKey().orElseThrow().identifier().toString()).toList());
        details.put("sets",level.getChunkSource().getGeneratorState().possibleStructureSets().stream().map(h->h.unwrapKey().orElseThrow().identifier().toString()).toList());
        long candidate=NexusBiomeSource.candidate(p.seed(),p.strongholdSpacing(),p.strongholdSeparation(),p.strongholdSalt(),0,0);
        var cp=new net.minecraft.world.level.ChunkPos((int)candidate,(int)(candidate>>>32));
        details.put("candidate",cp.toString());details.put("candidate_biome",source.createUncachedResolver(level.getChunkSource().randomState()).getNoiseBiome(cp.x()*4+2,0,cp.z()*4+2).unwrapKey().orElseThrow().identifier().toString());
        var saved=com.google.gson.JsonParser.parseString(Files.readString(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("gv2_nexus/chains.json"))).getAsJsonObject();
        BlockPos origin=p.arrival();for(var entry:saved.getAsJsonArray("worlds")){
            var w=entry.getAsJsonObject();if(w.getAsJsonObject("profile").get("id").getAsLong()==1&&w.has("arrival_pos"))origin=BlockPos.of(w.get("arrival_pos").getAsLong());}
        dev.govnoshevanie2.async.Locating.nearestMapStructure(level,StructureTags.EYE_OF_ENDER_LOCATED,origin,100,false,pos->{
            details.put("locate_result",pos==null?"null":pos.toShortString());
            if(pos==null){finish("Native Eye-of-Ender locator found no stronghold");return;}
            level.getChunkSource().updateChunkForced(cp,true);future=level.getChunkSource().getChunkFuture(cp.x(),cp.z(),net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS,true);
        },()->finish("locate failed"));
    }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done)return;try{
            if(++ticks>2400){finish("locate timed out");return;}
            if(future!=null&&future.isDone()){
                future.join();var p=level.nexusProfile();long c=NexusBiomeSource.candidate(p.seed(),p.strongholdSpacing(),p.strongholdSeparation(),p.strongholdSalt(),0,0);
                var cp=new net.minecraft.world.level.ChunkPos((int)c,(int)(c>>>32));
                var chunk=level.getChunkSource().getChunk(cp.x(),cp.z(),net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS,false);
                details.put("starts",chunk.getAllStarts().entrySet().stream().map(e->level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getKey(e.getKey())+":"+e.getValue().isValid()).toList());
                level.getChunkSource().updateChunkForced(cp,false);finish("");
            }
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}});
    }
    void finish(String error){if(done)return;done=true;details.put("passed",error.isEmpty());details.put("error",error);
        try{Files.writeString(Path.of(System.getProperty("gv2.nexusReport")),new Gson().toJson(details));}catch(Exception failure){throw new RuntimeException(failure);}}
}
