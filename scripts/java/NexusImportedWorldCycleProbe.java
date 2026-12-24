package dev.govnoshevanie2;

import com.google.gson.*;
import dev.govnoshevanie2.probe.NexusImportedWorldCycleProbeAccess;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import dev.govnoshevanie2.mixin.NexusTemplateAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Server-thread lifecycle probe for imported, native-codec version-3 Nexus worlds. */
public final class NexusImportedWorldCycleProbe implements ModInitializer {
    private static final long ID_A=720000000L, ID_B=720000001L;
    private NexusRuntimeProbeAccess manager;
    private NexusWorlds worlds;
    private NexusWorlds.World a,b;
    private Map<ResourceKey<Biome>,Holder<Biome>> expectedPalette=Map.of();
    private CompletableFuture<?> pending;
    private int stage,ticks;
    private int unloadAttempts;
    private int cleanupTicks;
    private long startedNanos;
    private String terminalError="";
    private boolean finishing;
    private boolean done;
    private boolean reservedIdsClaimed;
    private final JsonObject report=new JsonObject();

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done)return;
            try {
                if(++ticks>4800)throw new AssertionError("imported world cycle timed out");
                if(worlds==null){
                    worlds=NexusRuntimeProbeAccess.nexus$servers().get(server);
                    if(worlds==null)return;
                    manager=(NexusRuntimeProbeAccess)(Object)worlds;
                }
                if(finishing){cleanupTick(server);return;}
                if(pending!=null){if(!pending.isDone())return;pending.join();pending=null;completeChunk(server);}
                advance(server);
            } catch(Throwable failure){failure.printStackTrace();beginFinish(failure.toString());cleanupTick(server);}
        });
    }

    private void advance(MinecraftServer server) {
        if(stage==0){
            require(!manager.nexus$worlds().containsKey(ID_A)&&!manager.nexus$worlds().containsKey(ID_B),"reserved lifecycle fixture IDs are unused");
            reservedIdsClaimed=true;
            a=compileWorld(server,ID_A,0x71a44d9bL);
            manager.nexus$worlds().put(ID_A,a);
            NexusServerLevel level=manager.nexus$open(a);
            require(level.getMinY()==-64&&level.getHeight()==384,"A has requested build bounds");
            NexusBiomeSource source=(NexusBiomeSource)level.getChunkSource().getGenerator().getBiomeSource();
            require(!source.legacyGeometry,"A uses version-3 non-legacy native generation");
            expectedPalette=structureBiomePalette(a);
            report.addProperty("seedA",a.profile.seed());
            report.addProperty("importedFeatureSources",acceptedSourceCount(a.definitions,"accepted_features"));
            report.addProperty("importedStructureSources",acceptedSourceCount(a.definitions,"accepted_structures"));
            report.addProperty("nativePlacedFeatures",definitionCount(a.definitions,Registries.PLACED_FEATURE.identifier().toString()));
            report.addProperty("nativeStructures",definitionCount(a.definitions,Registries.STRUCTURE.identifier().toString()));
            report.addProperty("templateCount",templateIds(a).size());
            require(report.get("importedFeatureSources").getAsInt()>0,"A contains accepted imported feature sources");
            require(report.get("importedStructureSources").getAsInt()>0,"A contains accepted imported structure sources");
            require(!templateIds(a).isEmpty(),"A imports at least one native structure template for cache lifecycle verification");
            stage=1;request(level,0,0);return;
        }
        if(stage==2){
            b=compileWorld(server,ID_B,0x239df43bL);
            manager.nexus$worlds().put(ID_B,b);
            NexusServerLevel level=manager.nexus$open(b);
            require(level.getMinY()==-64&&level.getHeight()==384,"B has requested build bounds");
            require(!((NexusBiomeSource)level.getChunkSource().getGenerator().getBiomeSource()).legacyGeometry,"B uses version-3 non-legacy native generation");
            report.addProperty("seedB",b.profile.seed());
            report.addProperty("templateCacheAfterBOpen",cachedTemplates(server,b).size());
            a.lastUsed=server.overworld().getGameTime()-1201;
            stage=20;return;
        }
        if(stage==20){
            a.lastUsed=server.overworld().getGameTime()-1201;
            ((NexusImportedWorldCycleProbeAccess)(Object)worlds).nexus$unloadIdle(server.overworld().getGameTime());
            if(a.level!=null){if(++unloadAttempts>200)throw new AssertionError("A stayed loaded after normal idle-unload attempts");return;}
            require(manager.nexus$worlds().get(ID_A)==a,"A remains addressable in persistent world map after unload");
            report.addProperty("templateCacheAfterAClose",cachedTemplates(server,a).size());
            require(cachedTemplates(server,a).isEmpty(),"A template cache entries removed on close");
            a.level=manager.nexus$open(a);
            require(a.level!=null,"A reopened after B replaced registry holders");
            NexusBiomeSource reopened=(NexusBiomeSource)a.level.getChunkSource().getGenerator().getBiomeSource();
            int identityMatches=0;
            for(int i=0;i<a.profile.biomeCount();i++){
                ResourceKey<Biome> key=ResourceKey.create(Registries.BIOME,a.profile.key("biome/"+i));
                Holder<Biome> holder=expectedPalette.get(key);
                if(holder!=null){require(reopened.biomes.get(i)==holder,"reopened structure biome holder identity preserved: "+key.identifier());identityMatches++;}
            }
            require(identityMatches>0,"saved structures reference at least one palette biome");
            report.addProperty("structureBiomeHolderIdentityMatches",identityMatches);
            report.addProperty("templateCacheAfterAReopen",cachedTemplates(server,a).size());
            require(cachedTemplates(server,a).containsAll(templateIds(a)),"A template cache entries republished on reopen");
            stage=3;request(a.level,1,1);return;
        }
        if(stage==4){beginFinish("");cleanupTick(server);}
    }

    private void completeChunk(MinecraftServer server){
        if(stage==1){recordChunk(a,0,0);release(a,0,0);stage=2;return;}
        if(stage==3){recordChunk(a,1,1);release(a,1,1);stage=4;return;}
        throw new IllegalStateException("unexpected chunk completion at stage "+stage);
    }

    private void request(NexusServerLevel level,int x,int z){
        level.getChunkSource().updateChunkForced(new net.minecraft.world.level.ChunkPos(x,z),true);
        startedNanos=System.nanoTime();
        pending=level.getChunkSource().getChunkFuture(x,z,ChunkStatus.FULL,true);
    }

    private void recordChunk(NexusWorlds.World world,int x,int z){
        var level=world.level;
        var chunk=level.getChunkSource().getChunkNow(x,z);
        require(chunk!=null,"FULL chunk available at "+x+","+z);
        long nonAir=0;for(var section:chunk.getSections())if(!section.hasOnlyAir())for(int y=0;y<16;y++)for(int zz=0;zz<16;zz++)for(int xx=0;xx<16;xx++)if(!section.getBlockState(xx,y,zz).isAir())nonAir++;
        JsonArray chunks=report.has("chunks")?report.getAsJsonArray("chunks"):new JsonArray();if(!report.has("chunks"))report.add("chunks",chunks);
        JsonObject row=new JsonObject();row.addProperty("world",level.dimension().identifier().toString());row.addProperty("x",x);row.addProperty("z",z);row.addProperty("fullGenerationMs",(System.nanoTime()-startedNanos)/1_000_000L);row.addProperty("nonAirBlocks",nonAir);chunks.add(row);
    }

    private void release(NexusWorlds.World world,int x,int z){
        if(world.level!=null)world.level.getChunkSource().updateChunkForced(new net.minecraft.world.level.ChunkPos(x,z),false);
    }

    private NexusWorlds.World compileWorld(MinecraftServer server,long id,long seedBase){
        long seed=seedBase;
        while(NexusSourceSelection.legacyGeometry(seed))seed++;
        NexusProfile generated=NexusProfile.create(id,seed,id,0);
        NexusProfile profile=new NexusProfile(id,seed,id,0,-64,384,64,generated.geometry(),generated.terrain(),3,
                64,16,generated.strongholdSalt(),0,64,generated.gatewaySalt(),generated.initialTime(),1f,false,3);
        NexusCompiler.Result compiled=NexusCompiler.compile(server,profile,null);
        return new NexusWorlds.World(profile,compiled.definitions(),new NexusWorlds.Endpoint(Level.OVERWORLD,server.overworld().getRespawnData().pos()));
    }

    private static Map<ResourceKey<Biome>,Holder<Biome>> structureBiomePalette(NexusWorlds.World world){
        var result=new LinkedHashMap<ResourceKey<Biome>,Holder<Biome>>();
        var registry=world.level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        for(JsonElement item:world.definitions){JsonObject d=item.getAsJsonObject();if(!Registries.STRUCTURE.identifier().toString().equals(d.get("registry").getAsString()))continue;
            registry.get(net.minecraft.resources.Identifier.parse(d.get("id").getAsString())).ifPresent(holder->holder.value().biomes().forEach(b->b.unwrapKey().ifPresent(key->result.putIfAbsent(key,b))));}
        return result;
    }

    private static Set<net.minecraft.resources.Identifier> templateIds(NexusWorlds.World world){
        var ids=new LinkedHashSet<net.minecraft.resources.Identifier>();for(JsonElement item:world.definitions){JsonObject d=item.getAsJsonObject();if("govnoshevanie2:template".equals(d.get("registry").getAsString()))ids.add(net.minecraft.resources.Identifier.parse(d.get("id").getAsString()));}return ids;
    }
    private static Set<net.minecraft.resources.Identifier> cachedTemplates(MinecraftServer server,NexusWorlds.World world){
        var repo=((NexusTemplateAccess)server.getStructureTemplateManager()).nexus$repository();var present=new LinkedHashSet<net.minecraft.resources.Identifier>();for(var id:templateIds(world))if(repo.containsKey(id))present.add(id);return present;
    }
    private static int definitionCount(JsonArray defs,String registry){int n=0;for(JsonElement item:defs)if(registry.equals(item.getAsJsonObject().get("registry").getAsString()))n++;return n;}
    private static int acceptedSourceCount(JsonArray defs,String field){
        var ids=new HashSet<String>();
        for(JsonElement item:defs){JsonObject d=item.getAsJsonObject();if(!NexusImportedSources.REGISTRY.equals(d.get("registry").getAsString()))continue;
            JsonObject receipt=d.getAsJsonObject("value");if(!receipt.has("projects"))continue;
            for(JsonElement project:receipt.getAsJsonArray("projects")){JsonObject p=project.getAsJsonObject();
                if(p.has(field)&&!p.getAsJsonArray(field).isEmpty())ids.add(p.get("id").getAsString());}}
        return ids.size();
    }

    private void beginFinish(String error){if(finishing||done)return;terminalError=error;finishing=true;}
    private void cleanupTick(MinecraftServer server){
        if(done)return;
        cleanupTicks++;
        if(pending!=null){
            if(!pending.isDone()){
                if(cleanupTicks<4800)return;
                appendError("cleanup timed out waiting for generation future");
                report.addProperty("cleanupComplete",false);
                report.addProperty("activeReservedLevels",(a!=null&&a.level!=null?1:0)+(b!=null&&b.level!=null?1:0));
                writeReport();done=true;return;
            }else try{pending.join();}catch(Throwable failure){appendError("generation future: "+failure);}
            pending=null;
        }
        try{
            if(a!=null&&a.level!=null){release(a,0,0);release(a,1,1);a.lastUsed=server.overworld().getGameTime()-1201;}
            if(b!=null&&b.level!=null)b.lastUsed=server.overworld().getGameTime()-1201;
            if((a!=null&&a.level!=null)||(b!=null&&b.level!=null))
                ((NexusImportedWorldCycleProbeAccess)(Object)worlds).nexus$unloadIdle(server.overworld().getGameTime());
        }catch(Throwable failure){appendError("normal idle unload: "+failure);}
        boolean unloaded=(a==null||a.level==null)&&(b==null||b.level==null);
        if(unloaded){
            boolean cleanupSaved=true;
            try{
                if(reservedIdsClaimed){manager.nexus$worlds().remove(ID_A);manager.nexus$worlds().remove(ID_B);
                    ((NexusImportedWorldCycleProbeAccess)(Object)worlds).nexus$save();}
            }catch(Throwable failure){appendError("reserved profile cleanup: "+failure);cleanupSaved=false;}
            report.addProperty("cleanupComplete",cleanupSaved);writeReport();done=true;return;
        }
        if(cleanupTicks>=4800){appendError("cleanup timed out with reserved world levels still loaded");report.addProperty("cleanupComplete",false);report.addProperty("activeReservedLevels",(a!=null&&a.level!=null?1:0)+(b!=null&&b.level!=null?1:0));writeReport();done=true;}
    }
    private void appendError(String error){if(terminalError.isEmpty())terminalError=error;else if(!terminalError.contains(error))terminalError+="; "+error;}
    private void writeReport(){
        report.addProperty("status",terminalError.isEmpty()?"PASS":"FAIL");report.addProperty("error",terminalError);
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(report));}
        catch(Exception failure){throw new RuntimeException(failure);}
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
