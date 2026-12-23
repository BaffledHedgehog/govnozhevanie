package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import static dev.govnoshevanie2.NexusJson.*;

/** Immutable compiled spawn tickets. World-generation workers only read published snapshots. */
public final class NexusSpawnPools {
    public static final String REGISTRY="govnoshevanie2:spawn_pool";
    private static final String COHORT="gv2_nexus_cohort_";
    private static final Map<MinecraftServer,Map<Long,Pool>> POOLS=new ConcurrentHashMap<>();
    private static final ThreadLocal<NexusSpawnPoolRules.Entry> CURRENT=new ThreadLocal<>();
    private NexusSpawnPools() {}

    public record Pool(List<NexusSpawnPoolRules.Entry> entries,List<List<Integer>> biomeIndexes) {
        public Pool {
            entries=List.copyOf(entries);
            var copy=new ArrayList<List<Integer>>();
            if(entries.isEmpty()||entries.size()>1024||biomeIndexes.isEmpty()||biomeIndexes.size()>100)
                throw new IllegalArgumentException("Invalid Nexus spawn pool size");
            for(var entry:entries)if(Identifier.tryParse(entry.id())==null||!NexusEntitySpawnRules.allowed(entry.id()))
                throw new IllegalArgumentException("Invalid Nexus spawn pool type: "+entry.id());
            for(var indexes:biomeIndexes){
                var seen=new HashSet<Integer>();
                for(int index:indexes)if(index<0||index>=entries.size()||!seen.add(index))
                    throw new IllegalArgumentException("Invalid Nexus biome spawn index");
                if(indexes.isEmpty())throw new IllegalArgumentException("Empty Nexus biome spawn subset");
                copy.add(List.copyOf(indexes));
            }
            biomeIndexes=List.copyOf(copy);
        }
        public List<NexusSpawnPoolRules.Entry> biome(int index){
            return biomeIndexes.get(Math.floorMod(index,biomeIndexes.size())).stream().map(entries::get).toList();
        }
        public JsonObject json(){
            var tickets=new JsonArray();for(var entry:entries)tickets.add(object("id",entry.id(),"variant_seed",entry.variantSeed()));
            var biomes=new JsonArray();for(var indexes:biomeIndexes){var a=new JsonArray();indexes.forEach(a::add);biomes.add(a);}
            return object("version",1,"entries",tickets,"biome_indexes",biomes);
        }
        public static Pool read(JsonObject json){
            if(json.get("version").getAsInt()!=1)throw new IllegalArgumentException("Unsupported Nexus spawn pool version");
            var entries=new ArrayList<NexusSpawnPoolRules.Entry>();
            for(var value:json.getAsJsonArray("entries")){var e=value.getAsJsonObject();entries.add(new NexusSpawnPoolRules.Entry(e.get("id").getAsString(),e.get("variant_seed").getAsLong()));}
            var biomes=new ArrayList<List<Integer>>();
            for(var value:json.getAsJsonArray("biome_indexes")){var indexes=new ArrayList<Integer>();for(var index:value.getAsJsonArray())indexes.add(index.getAsInt());biomes.add(indexes);}
            return new Pool(entries,biomes);
        }
    }

    static Pool create(MinecraftServer server,NexusProfile profile){
        var candidates=NexusEntitySpawning.catalog(server.overworld()).stream().map(Identifier::toString).toList();
        var entries=NexusSpawnPoolRules.world(profile.seed(),candidates,NexusSpecialMobs.slotAvailable(profile,2));
        var biomes=new ArrayList<List<Integer>>();
        for(int i=0;i<profile.biomeCount();i++){
            var selected=NexusSpawnPoolRules.biome(profile.seed(),i,entries);
            var indexes=new ArrayList<Integer>();
            for(var entry:selected)indexes.add(entries.indexOf(entry));
            biomes.add(indexes);
        }
        return new Pool(entries,biomes);
    }
    static Pool saved(JsonArray definitions){
        for(var value:definitions){var d=value.getAsJsonObject();if(REGISTRY.equals(d.get("registry").getAsString()))return Pool.read(d.getAsJsonObject("value"));}
        return null;
    }
    static JsonObject definition(NexusProfile profile,Pool pool){return object("registry",REGISTRY,"id",profile.key("spawn_pool").toString(),"value",pool.json());}
    static void install(MinecraftServer server,NexusProfile profile,Pool pool){
        POOLS.compute(server,(ignored,previous)->{var next=new HashMap<Long,Pool>();if(previous!=null)next.putAll(previous);next.put(profile.id(),pool);return Map.copyOf(next);});
    }
    public static void clear(MinecraftServer server){POOLS.remove(server);}
    public static Pool get(MinecraftServer server,NexusProfile profile){var worlds=POOLS.get(server);return worlds==null?null:worlds.get(profile.id());}
    /** Main-thread legacy/fixture fallback; compilation normally installs before level publication. */
    static Pool ensure(ServerLevel level,NexusProfile profile){
        var found=get(level.getServer(),profile);if(found!=null)return found;
        if(!level.getServer().isSameThread())throw new IllegalStateException("Cannot generate a spawn pool on a world-generation worker");
        found=create(level.getServer(),profile);install(level.getServer(),profile,found);return found;
    }
    public static int biomeIndex(ServerLevel level,NexusProfile profile,BlockPos pos){
        if(!level.hasChunkAt(pos))return 0;
        var key=level.getBiome(pos).unwrapKey();
        if(key.isPresent()){
            String prefix=profile.key("biome/").toString(),id=key.get().identifier().toString();
            if(id.startsWith(prefix))try{return Integer.parseInt(id.substring(prefix.length()));}catch(NumberFormatException ignored){}
        }
        // Native-level fixtures and legacy foreign biomes have a stable first-biome fallback.
        return 0;
    }
    static List<NexusSpawnPoolRules.Entry> at(ServerLevel level,NexusProfile profile,BlockPos pos){
        if(!level.hasChunkAt(pos))return List.of();
        var pool=get(level.getServer(),profile);return pool==null?List.of():pool.biome(biomeIndex(level,profile,pos));
    }
    public static boolean contains(ServerLevel level,NexusProfile profile,BlockPos pos,NexusSpawnPoolRules.Entry entry){
        return level.hasChunkAt(pos)&&at(level,profile,pos).contains(entry);
    }
    public static boolean allowsNative(ServerLevel level,BlockPos pos,EntityType<?> type){
        if(!level.hasChunkAt(pos))return false;
        var profile=NexusWorlds.profile(level);if(profile==null)return true;
        String id=BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
        return at(level,profile,pos).stream().anyMatch(entry->entry.id().equals(id));
    }
    /** Duplicate native IDs contribute duplicate weight, while their cohort tickets stay separate. */
    static void ecology(JsonObject attrs,Pool pool,int biome,ServerLevel catalogLevel){
        var groups=object();var weights=new LinkedHashMap<Identifier,Integer>();
        for(var entry:pool.biome(biome)){
            var id=Identifier.parse(entry.id());
            if(id.getNamespace().equals("minecraft")&&NexusEntitySpawning.isMob(catalogLevel,id))weights.merge(id,1,Integer::sum);
        }
        for(var category:MobCategory.values()){
            if(category==MobCategory.MISC)continue;
            var species=new JsonArray();
            for(var weighted:weights.entrySet()){
                var type=BuiltInRegistries.ENTITY_TYPE.getValue(weighted.getKey());
                if(type!=null&&type.getCategory()==category)species.add(object("type",weighted.getKey().toString(),"weight",weighted.getValue(),"count",1));
            }
            if(!species.isEmpty())groups.add(category.getName(),species);
        }
        attrs.add("minecraft:gameplay/natural_mob_spawns",object("modifier","override","argument",object("spawn_costs",object(),"spawns_by_category",groups)));
    }

    public static <T> T in(NexusSpawnPoolRules.Entry entry,Supplier<T> action){
        var previous=CURRENT.get();CURRENT.set(entry);
        try{return action.get();}finally{if(previous==null)CURRENT.remove();else CURRENT.set(previous);}
    }
    public static long seed(long fallback){var entry=CURRENT.get();return entry==null?fallback:entry.variantSeed();}
    public static Long cohort(Entity entity){
        for(String tag:entity.entityTags())if(tag.startsWith(COHORT))try{return Long.parseLong(tag.substring(COHORT.length()));}catch(NumberFormatException ignored){}
        return null;
    }
    public static void mark(Entity entity,NexusSpawnPoolRules.Entry entry){
        for(String tag:List.copyOf(entity.entityTags()))if(tag.startsWith(COHORT))entity.removeTag(tag);
        entity.addTag(COHORT+entry.variantSeed());
    }
    static void markCurrent(Entity entity){var entry=CURRENT.get();if(entry!=null)mark(entity,entry);}
    public static RandomSource random(Entity entity){
        Long seed=cohort(entity);var current=CURRENT.get();
        if(seed==null&&current!=null)seed=current.variantSeed();
        return seed==null?entity.getRandom():RandomSource.create(seed^((long)BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().hashCode()*0x9e3779b97f4a7c15L));
    }
}
