package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Console-only integration checks for persistent tickets and scoped variant generation. */
public final class NexusSpawnPoolChecks {
    public static void run(ServerLevel level,NexusProfile profile,Vec3 at,List<String> checks){
        var pool=NexusSpawnPools.ensure(level,profile);
        require(pool.equals(NexusSpawnPools.Pool.read(pool.json())),"pool JSON roundtrip preserves ticket order/seeds/biome indexes");
        var definitions=new JsonArray();definitions.add(NexusSpawnPools.definition(profile,pool));
        require(pool.equals(NexusSpawnPools.saved(definitions)),"custom saved definition restores same pool");
        for(int biome=0;biome<profile.biomeCount();biome++){
            var attrs=new JsonObject();NexusSpawnPools.ecology(attrs,pool,biome,level);
            verifyNative(level,pool,biome,attrs);
            require(pool.entries().containsAll(pool.biome(biome)),"runtime biome is subset of persisted world tickets");
        }
        boolean malformed=false;
        try{new NexusSpawnPools.Pool(pool.entries(),List.of(List.of(pool.entries().size())));}catch(IllegalArgumentException expected){malformed=true;}
        require(malformed,"out-of-range persisted biome index rejected");

        var first=new NexusSpawnPoolRules.Entry("minecraft:arrow",112233);
        var second=new NexusSpawnPoolRules.Entry("minecraft:arrow",998877);
        long one=NexusSpawnPools.in(first,()->NexusProjectileSpawns.settings(profile,Identifier.parse(first.id())).nextLong());
        long repeat=NexusSpawnPools.in(first,()->NexusProjectileSpawns.settings(profile,Identifier.parse(first.id())).nextLong());
        long two=NexusSpawnPools.in(second,()->NexusProjectileSpawns.settings(profile,Identifier.parse(second.id())).nextLong());
        require(one==repeat&&one!=two,"same projectile ID has stable per-ticket different settings");
        var objectId=Identifier.withDefaultNamespace("item");
        long objectOne=NexusSpawnPools.in(first,()->NexusObjectSpawns.settings(profile,objectId).nextLong());
        long objectTwo=NexusSpawnPools.in(second,()->NexusObjectSpawns.settings(profile,objectId).nextLong());
        require(objectOne!=objectTwo,"same object ID has separate cohort settings");
        long fallback=723456;
        try{NexusSpawnPools.in(first,()->{throw new IllegalStateException("fixture scope exit");});}catch(IllegalStateException expected){}
        require(NexusSpawnPools.seed(fallback)==fallback,"variant scope cleaned after exceptional exit");
        NexusSpawnPools.in(first,()->{
            require(NexusSpawnPools.seed(0)==first.variantSeed(),"outer cohort context installed");
            NexusSpawnPools.in(second,()->{require(NexusSpawnPools.seed(0)==second.variantSeed(),"inner context installed");return null;});
            require(NexusSpawnPools.seed(0)==first.variantSeed(),"nested context restores outer seed");return null;
        });
        var arrow=NexusEntitySpawning.create(level,first,at,profile);
        require(arrow!=null,"cohort factory creates actual native arrow");
        try{
            require(Objects.equals(NexusSpawnPools.cohort(arrow),first.variantSeed()),"factory marks actual entity cohort");
            var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());
            require(arrow.save(output),"native cohort entity saves");
            var loaded=EntityType.loadEntityRecursive(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()),level,EntitySpawnReason.LOAD,EntityProcessor.NOP);
            require(loaded!=null,"native cohort entity reloads");
            try{require(Objects.equals(NexusSpawnPools.cohort(loaded),first.variantSeed()),"cohort survives native entity NBT roundtrip");}
            finally{NexusEntitySpawning.discardGraph(loaded);}
        }finally{NexusEntitySpawning.discardGraph(arrow);}
        duplicateCap(level,profile,at);
        director(level,profile,at,pool);
        spawners(level,profile,at,pool);
        checks.add("Spawn pools: persisted ticket/index JSON roundtrip; every biome subset/native table exact weights; malformed indexes; same-ID distinct object/projectile settings; nested/exception-safe contexts; native entity cohort save/load; duplicate cohorts share native cap");
    }

    /** Also usable by terrain fixtures immediately after compiling either fork branch. */
    static void compiled(ServerLevel level,NexusProfile profile,JsonArray definitions){
        var pool=NexusSpawnPools.saved(definitions);require(pool!=null,"compiler persisted spawn pool");int biomes=0;
        for(var value:definitions){var d=value.getAsJsonObject();if(!d.get("registry").getAsString().equals("minecraft:worldgen/biome"))continue;
            String id=d.get("id").getAsString();int index=Integer.parseInt(id.substring(id.lastIndexOf('/')+1));
            verifyNative(level,pool,index,d.getAsJsonObject("value").getAsJsonObject("attributes"));biomes++;
        }
        require(biomes==profile.biomeCount(),"every compiled biome, including native palette forks, receives same persisted subset");
    }
    private static void verifyNative(ServerLevel level,NexusSpawnPools.Pool pool,int biome,JsonObject attrs){
        var expected=new TreeMap<String,Integer>();
        for(var entry:pool.biome(biome)){
            var id=Identifier.parse(entry.id());var type=BuiltInRegistries.ENTITY_TYPE.getValue(id);
            if(id.getNamespace().equals("minecraft")&&NexusEntitySpawning.isMob(level,id)&&type.getCategory()!=MobCategory.MISC)expected.merge(entry.id(),1,Integer::sum);
        }
        var actual=new TreeMap<String,Integer>();
        var groups=attrs.getAsJsonObject("minecraft:gameplay/natural_mob_spawns").getAsJsonObject("argument").getAsJsonObject("spawns_by_category");
        for(var category:groups.entrySet())for(var value:category.getValue().getAsJsonArray()){
            var spawn=value.getAsJsonObject();String id=spawn.get("type").getAsString();
            require(!actual.containsKey(id),"duplicate native IDs aggregate their ticket weight");
            actual.put(id,spawn.get("weight").getAsInt());
        }
        require(actual.equals(expected),"native biome tables contain exactly native Mob tickets with duplicate weights");
    }
    private static void duplicateCap(ServerLevel level,NexusProfile profile,Vec3 at){
        var owned=new ArrayList<Entity>();var id=Identifier.withDefaultNamespace("cow");
        try{
            for(int i=0;i<3;i++){
                var cow=EntityTypes.COW.create(level,EntitySpawnReason.TRIGGERED);cow.setPos(at);cow.setNoAi(true);
                NexusSpawnPools.mark(cow,new NexusSpawnPoolRules.Entry(id.toString(),100+i));NexusEcology.mark(level,cow,id);
                require(level.addFreshEntity(cow),"duplicate-cohort native insertion");owned.add(cow);
            }
            require(!NexusEcology.canSpawn(level,id,at),"different cohort seeds do not create extra native population cap slots");
        }finally{owned.forEach(NexusEntitySpawning::discardGraph);}
    }
    private static void director(ServerLevel level,NexusProfile profile,Vec3 at,NexusSpawnPools.Pool previous){
        var first=new NexusSpawnPoolRules.Entry("minecraft:arrow",112233);
        var second=new NexusSpawnPoolRules.Entry("minecraft:arrow",998877);
        var actor=ProbeActors.create(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GV2Pool"));
        actor.setPos(at);actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var area=net.minecraft.world.phys.AABB.ofSize(at,100,100,100);
        int total=0;
        try{
            for(int selected=0;selected<2;selected++){
                var indexes=new ArrayList<List<Integer>>();for(int i=0;i<profile.biomeCount();i++)indexes.add(List.of(selected));
                NexusSpawnPools.install(level.getServer(),profile,new NexusSpawnPools.Pool(List.of(first,second),indexes));
                long seed=selected==0?first.variantSeed():second.variantSeed();
                for(int round=0;round<4;round++){
                    int count=NexusEcology.spawnPoolRound(level,profile,List.of(actor));
                    require(count<=NexusEcologyRules.MAX_SPAWNS_PER_INTERVAL,"entry director keeps bounded lane budget");total+=count;
                    for(var entity:level.getEntities(null,area))if(entity.getType()==EntityTypes.ARROW&&NexusSpawnPools.cohort(entity)!=null){
                        require(Objects.equals(NexusSpawnPools.cohort(entity),seed),"actual managed director selects cohort from the actual biome subset");
                        NexusEntitySpawning.discardGraph(entity);
                    }
                }
            }
            require(total>=4,"entry-aware director performs actual managed insertions, got "+total);
        }finally{
            NexusSpawnPools.install(level.getServer(),profile,previous);actor.discard();
            for(var entity:level.getEntities(null,area))if(entity.getType()==EntityTypes.ARROW&&NexusSpawnPools.cohort(entity)!=null)
                NexusEntitySpawning.discardGraph(entity);
        }
    }
    private static void spawners(ServerLevel level,NexusProfile profile,Vec3 at,NexusSpawnPools.Pool previous){
        var cart=EntityTypes.SPAWNER_MINECART.create(level,EntitySpawnReason.TRIGGERED);
        var spawner=cart.getSpawner();var pos=BlockPos.containing(at);
        var self=new NexusSpawnPoolRules.Entry("minecraft:spawner_minecart",411);
        var first=new NexusSpawnPoolRules.Entry("minecraft:arrow",422);
        var second=new NexusSpawnPoolRules.Entry("minecraft:arrow",433);
        try{
            require(((NexusSpawnerAccess)spawner).gv2$isMinecart(),"native spawner cart constructor identifies its host");
            var onlySelf=new ArrayList<List<Integer>>();for(int i=0;i<profile.biomeCount();i++)onlySelf.add(List.of(0));
            NexusSpawnPools.install(level.getServer(),profile,new NexusSpawnPools.Pool(List.of(self,first,second),onlySelf));
            require(NexusEntitySpawning.selectSpawnerEntry(level,spawner,profile,at)==null,"all-cart biome yields no nested cart/default-pig selection");
            require(!NexusEntitySpawning.spawnerEntryAllowed(level,spawner,profile,pos,self),"a spawner cart may not retain a self-spawning ticket");
            var block=new net.minecraft.world.level.BaseSpawner(){public void broadcastEvent(net.minecraft.world.level.Level l,BlockPos p,int event){}};
            require(NexusEntitySpawning.selectSpawnerEntry(level,block,profile,at).equals(self),"ordinary block spawners retain allowed nested-cart entries");
            // Exercise the same current-biome lookup and reselect decision used on each native tick.
            // Changing the installed subset models the input change when a moving cart enters another biome.
            for(var ticket:List.of(first,second)){
                var indexes=new ArrayList<List<Integer>>();int selected=ticket.equals(first)?1:2;
                for(int i=0;i<profile.biomeCount();i++)indexes.add(List.of(selected));
                NexusSpawnPools.install(level.getServer(),profile,new NexusSpawnPools.Pool(List.of(self,first,second),indexes));
                if(ticket.equals(second))require(!NexusEntitySpawning.spawnerEntryAllowed(level,spawner,profile,pos,first),"old cohort rejected after entering a different biome subset");
                var chosen=NexusEntitySpawning.selectSpawnerEntry(level,spawner,profile,at);
                require(ticket.equals(chosen)&&NexusEntitySpawning.spawnerEntryAllowed(level,spawner,profile,pos,chosen),"cart reselects allowed cohort in current biome");
            }
            var both=new ArrayList<List<Integer>>();for(int i=0;i<profile.biomeCount();i++)both.add(List.of(1,2));
            NexusSpawnPools.install(level.getServer(),profile,new NexusSpawnPools.Pool(List.of(self,first,second),both));
            var choices=new HashSet<NexusSpawnPoolRules.Entry>();
            var seeds=new SplittableRandom(0x263ca47L);
            for(int i=0;i<16;i++){
                var cohort=new NexusSpawnPoolRules.Entry(self.id(),seeds.nextLong());
                var chosen=NexusSpawnPools.in(cohort,()->NexusEntitySpawning.selectSpawnerEntry(level,spawner,profile,at));
                require(chosen.equals(NexusSpawnPools.in(cohort,()->NexusEntitySpawning.selectSpawnerEntry(level,spawner,profile,at))),"cart cohort keeps stable content selection at the same position");
                choices.add(chosen);
            }
            require(choices.size()>1,"different cart cohort seeds vary contents at the same position");
        }finally{cart.discard();NexusSpawnPools.install(level.getServer(),profile,previous);}
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
