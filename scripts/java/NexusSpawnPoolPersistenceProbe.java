package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Prepare and restore in different JVMs: each full definition set is compiled once per boot. */
public final class NexusSpawnPoolPersistenceProbe implements ModInitializer {
    private static final Gson JSON=new Gson();
    private static final long PROFILE_ID=0x504f4f4c50524550L;
    private final List<String> checks=new ArrayList<>();
    private final List<Map<String,Object>> profiles=new ArrayList<>();
    private int age;
    private boolean finished;

    @Override public void onInitialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(finished||++age<40)return;
            finished=true;
            String phase=System.getProperty("gv2.spawnPoolPersistencePhase","");
            String error="";
            try{
                var work=Path.of(System.getProperty("gv2.spawnPoolPersistenceWork")).toAbsolutePath().normalize();
                Files.createDirectories(work);
                var snapshot=work.resolve("definitions.json");
                if(phase.equals("prepare"))prepare(server,snapshot);
                else if(phase.equals("verify"))verify(server,snapshot);
                else throw new IllegalArgumentException("Unknown persistence phase: "+phase);
            }catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
            try{
                var report=Path.of(System.getProperty("gv2.spawnPoolPersistenceReport"));
                var temporary=report.resolveSibling(report.getFileName()+".tmp");
                Files.writeString(temporary,JSON.toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","phase",phase,
                        "process_id",ProcessHandle.current().pid(),"checks",checks,"profiles",profiles,"error",error)));
                Files.move(temporary,report,StandardCopyOption.REPLACE_EXISTING);
            }catch(Exception failure){throw new IllegalStateException("Cannot write pool persistence report",failure);}
        });
    }

    private void prepare(MinecraftServer server,Path snapshot)throws Exception{
        var records=new JsonArray();
        for(boolean fork:new boolean[]{false,true}){
            long seed=0;while(seed<4096&&NexusAtlasRules.overworldFork(seed)!=fork)seed++;
            require(seed<4096,"bounded fork/nonfork seed search");
            var generated=NexusProfile.create(PROFILE_ID+(fork?1:0),seed,PROFILE_ID,0);
            var profile=new NexusProfile(generated.id(),seed,PROFILE_ID,0,-64,384,64,
                    generated.geometry(),generated.terrain(),2,48,12,generated.strongholdSalt(),1,64,5,6000,1,false,2);
            require(NexusSpawnPools.get(server,profile)==null,"fixture profile not installed before prepare compile");
            var compiled=NexusCompiler.compile(server,profile,null);
            var pool=NexusSpawnPools.saved(compiled.definitions());
            require(pool!=null,"compiler persisted spawn pool");
            NexusSpawnPoolChecks.compiled(server.overworld(),profile,compiled.definitions());
            require(pool.equals(NexusSpawnPools.get(server,profile)),"prepared pool matches installed immutable pool");
            var record=new JsonObject();record.addProperty("fork",fork);record.add("profile",profile.json());
            record.add("definitions",compiled.definitions().deepCopy());record.add("pool",pool.json());
            record.add("native_spawns",nativeSpawns(compiled.definitions()));records.add(record);
            metric(fork,profile,compiled.definitions(),pool);
            checks.add("prepare fork="+fork+": native compile, persisted tickets/seeds/indexes, exact native biome membership and duplicate weights");
        }
        var root=new JsonObject();root.addProperty("version",1);root.add("profiles",records);
        var temporary=snapshot.resolveSibling("definitions.json.tmp");
        Files.writeString(temporary,JSON.toJson(root));
        Files.move(temporary,snapshot,StandardCopyOption.REPLACE_EXISTING);
        checks.add("Two complete profile/definition/pool snapshots written outside NexusWorlds manager; no fixture profiles registered for automatic startup reload");
    }

    private void verify(MinecraftServer server,Path snapshot)throws Exception{
        var root=JsonParser.parseString(Files.readString(snapshot)).getAsJsonObject();
        require(root.get("version").getAsInt()==1,"snapshot version");
        var records=root.getAsJsonArray("profiles");require(records.size()==2,"both fork branches saved");
        int forks=0;
        for(var value:records){
            var record=value.getAsJsonObject();boolean fork=record.get("fork").getAsBoolean();if(fork)forks++;
            var profile=NexusProfile.read(record.getAsJsonObject("profile"));
            require(profile.id()==PROFILE_ID+(fork?1:0),"snapshot contains only fixture-owned profile IDs");
            require(profile.generatorVersion()==2&&profile.biomeCount()==2&&profile.minY()==-64&&profile.height()==384,"small modern fixture geometry retained");
            require(NexusAtlasRules.overworldFork(profile.seed())==fork,"snapshot retains intended terrain branch");
            require(NexusSpawnPools.get(server,profile)==null,"fresh JVM did not auto-install fixture profile");
            var expected=NexusSpawnPools.Pool.read(record.getAsJsonObject("pool"));
            var saved=record.getAsJsonArray("definitions");
            require(expected.equals(NexusSpawnPools.saved(saved)),"disk definitions and separately saved pool agree");
            // Exactly one compile for this profile in this fresh JVM. Recompiling here duplicates native clock keys.
            var restored=NexusCompiler.compile(server,profile,saved);
            NexusSpawnPoolChecks.compiled(server.overworld(),profile,restored.definitions());
            var pool=NexusSpawnPools.saved(restored.definitions());
            require(expected.equals(pool),"restored pool retains every entry ID, cohort seed, duplicate ticket and biome index");
            require(expected.json().equals(pool.json()),"restored metadata JSON equals prepared metadata");
            require(expected.equals(NexusSpawnPools.get(server,profile)),"restored immutable pool installed before any level opens");
            require(record.get("native_spawns").equals(nativeSpawns(restored.definitions())),"all native biome tables and aggregate duplicate weights survive fresh JVM restoration");
            metric(fork,profile,restored.definitions(),pool);
            checks.add("verify fork="+fork+": complete definitions restored once in fresh JVM; IDs, seeds, biome indexes, installed pool and all native biome weights identical");
        }
        require(forks==1,"one fork and one nonfork restored");
    }

    private static JsonObject nativeSpawns(JsonArray definitions){
        var result=new JsonObject();
        for(var value:definitions){var d=value.getAsJsonObject();
            if(!d.get("registry").getAsString().equals("minecraft:worldgen/biome"))continue;
            result.add(d.get("id").getAsString(),d.getAsJsonObject("value").getAsJsonObject("attributes")
                    .get("minecraft:gameplay/natural_mob_spawns").deepCopy());
        }
        return result;
    }
    private void metric(boolean fork,NexusProfile profile,JsonArray definitions,NexusSpawnPools.Pool pool){
        profiles.add(Map.of("fork",fork,"id",profile.id(),"seed",profile.seed(),"definitions",definitions.size(),
                "entries",pool.entries().size(),"biomes",pool.biomeIndexes().size(),
                "duplicate_id_tickets",pool.entries().size()-pool.entries().stream().map(NexusSpawnPoolRules.Entry::id).distinct().count()));
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
