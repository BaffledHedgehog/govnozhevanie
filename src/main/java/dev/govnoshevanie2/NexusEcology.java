package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Managed loaded-entity accounting; all position/collision work stays in loaded chunks. */
public final class NexusEcology {
    private static final String TYPE="gv2_nexus_entity_",EXPIRY="gv2_nexus_expiry_",LEGACY="gv2_nexus_ecology_";
    private record Entry(Entity entity,Identifier type,long expiry) {}
    private static final class State {
        final Map<UUID,Entry> loaded=new HashMap<>();
        final Map<Identifier,Integer> counts=new HashMap<>();
        final PriorityQueue<Entry> expiry=new PriorityQueue<>(Comparator.comparingLong(Entry::expiry));
    }
    private static final Map<ServerLevel,State> STATES=new IdentityHashMap<>();
    private NexusEcology() {}
    public static void initialize() {
        ServerEntityEvents.ENTITY_LOAD.register(NexusEcology::loaded);
        ServerEntityEvents.ENTITY_UNLOAD.register(NexusEcology::unloaded);
        ServerTickEvents.END_LEVEL_TICK.register(NexusEcology::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{STATES.keySet().removeIf(level->level.getServer()==server);NexusSpawnPools.clear(server);});
    }
    private static State state(ServerLevel level){return STATES.computeIfAbsent(level,k->new State());}
    private static Identifier type(Entity entity) {
        for(String tag:entity.entityTags())if(tag.startsWith(TYPE))return Identifier.tryParse(tag.substring(TYPE.length()));
        for(String tag:entity.entityTags())if(tag.startsWith(LEGACY))return Identifier.tryParse("gv2:"+tag.substring(LEGACY.length()));
        return null;
    }
    private static void loaded(Entity entity,ServerLevel level) {
        var id=type(entity);
        var parent=NexusProjectileChildren.parent();
        if(id==null&&parent!=null&&parent.level()==level){
            id=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            if(!canSpawn(level,id,entity.position())){
                if(entity instanceof net.minecraft.world.entity.ExperienceOrb source){
                    var state=STATES.get(level);
                    if(state!=null)for(var candidate:state.loaded.values())
                        if(candidate.entity() instanceof net.minecraft.world.entity.ExperienceOrb target
                                &&!target.isRemoved()&&target.distanceToSqr(source)<256
                                &&ExperienceOrbMerge.merge(target,source))return;
                }
                entity.discard();return;
            }
            mark(level,entity,id);
        }
        if(id==null)return;
        var state=state(level);if(state.loaded.containsKey(entity.getUUID()))return;
        long expiry=0;
        for(String tag:entity.entityTags())if(tag.startsWith(EXPIRY))try{expiry=Long.parseLong(tag.substring(EXPIRY.length()));}catch(NumberFormatException ignored){}
        var entry=new Entry(entity,id,expiry);state.loaded.put(entity.getUUID(),entry);state.counts.merge(id,1,Integer::sum);
        if(expiry>0)state.expiry.add(entry);
    }
    private static void unloaded(Entity entity,ServerLevel level) {
        var state=STATES.get(level);if(state==null)return;
        var entry=state.loaded.remove(entity.getUUID());if(entry==null)return;
        state.counts.computeIfPresent(entry.type(),(id,n)->n<=1?null:n-1);
        if(entry.expiry()>0)state.expiry.remove(entry);
    }
    public static void mark(ServerLevel level,Entity entity,Identifier id) {
        for(String tag:List.copyOf(entity.entityTags()))if(tag.startsWith(TYPE)||tag.startsWith(EXPIRY))entity.removeTag(tag);
        entity.addTag(TYPE+id);
        int ttl=NexusEntitySpawnRules.lifetime(id.toString(),entity instanceof Mob);
        if(ttl>0)entity.addTag(EXPIRY+(level.getGameTime()+ttl));
    }
    /** Enroll a native successor created after this class's ENTITY_LOAD listener ran. */
    static void enroll(ServerLevel level,Entity entity,Identifier id){mark(level,entity,id);loaded(entity,level);}
    public static boolean canSpawn(ServerLevel level,Identifier id,Vec3 at) {
        var state=state(level);
        boolean mob=NexusEntitySpawning.isMob(level,id);
        if(state.loaded.size()>=NexusEcologyRules.MAX_WORLD_MOBS||state.counts.getOrDefault(id,0)>=NexusEntitySpawnRules.cap(id.toString(),mob))return false;
        int nearby=0,living=0,localLiving=0;
        var area=AABB.ofSize(at,144,144,144);
        for(var entry:state.loaded.values())if(!entry.entity().isRemoved()){
            boolean local=entry.entity().getBoundingBox().intersects(area);
            if(local&&++nearby>=NexusEcologyRules.MAX_LOCAL_MOBS)return false;
            if(entry.entity() instanceof Mob){living++;if(local)localLiving++;}
        }
        return !mob||living<NexusEcologyRules.MAX_WORLD_LIVING_MOBS&&localLiving<NexusEcologyRules.MAX_LOCAL_LIVING_MOBS;
    }
    /** Preserve factory custom IDs; native jockeys otherwise count as their real native species. */
    static Identifier identity(Entity entity) {
        var marked=type(entity);
        return marked==null?net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()):marked;
    }
    /** Includes every pending rider in the same graph before any entity is added. */
    public static boolean canSpawnGraph(ServerLevel level,Entity root,Identifier rootId) {
        var graph=NexusEntitySpawning.graph(root);if(graph.isEmpty())return false;
        var state=state(level);
        if(state.loaded.size()+graph.size()>NexusEcologyRules.MAX_WORLD_MOBS)return false;
        long living=state.loaded.values().stream().filter(e->!e.entity().isRemoved()&&e.entity() instanceof Mob).count();
        long pendingLiving=graph.stream().filter(e->e instanceof Mob).count();
        if(pendingLiving>0&&living+pendingLiving>NexusEcologyRules.MAX_WORLD_LIVING_MOBS)return false;
        var pending=new HashMap<Identifier,Integer>();
        for(var entity:graph){
            if(entity.isRemoved()||state.loaded.containsKey(entity.getUUID()))return false;
            var id=entity==root?rootId:identity(entity);
            int count=pending.merge(id,1,Integer::sum);
            if(state.counts.getOrDefault(id,0)+count>NexusEntitySpawnRules.cap(id.toString(),entity instanceof Mob))return false;
        }
        for(var entity:graph){
            int nearby=0,localLiving=0;var area=AABB.ofSize(entity.position(),144,144,144);
            for(var existing:state.loaded.values())if(!existing.entity().isRemoved()&&existing.entity().getBoundingBox().intersects(area)){nearby++;if(existing.entity() instanceof Mob)localLiving++;}
            for(var candidate:graph)if(candidate.getBoundingBox().intersects(area)){nearby++;if(candidate instanceof Mob)localLiving++;}
            if(nearby>NexusEcologyRules.MAX_LOCAL_MOBS)return false;
            if(pendingLiving>0&&localLiving>NexusEcologyRules.MAX_LOCAL_LIVING_MOBS)return false;
        }
        return true;
    }
    public static void markGraph(ServerLevel level,Entity root,Identifier rootId) {
        for(var entity:NexusEntitySpawning.graph(root))mark(level,entity,entity==root?rootId:identity(entity));
    }
    static void tick(ServerLevel level) {
        var state=state(level);int cleanup=0;
        while(!state.expiry.isEmpty()&&state.expiry.peek().expiry()<=level.getGameTime()&&cleanup++<16){var entry=state.expiry.poll();if(!entry.entity().isRemoved())entry.entity().discard();}
        var profile=NexusWorlds.profile(level);
        if(profile==null||!level.getGameRules().get(GameRules.SPAWN_MOBS)||Math.floorMod(level.getServer().getTickCount()+profile.id(),NexusEcologyRules.TICK_INTERVAL)!=0)return;
        if(state.loaded.size()>=NexusEcologyRules.MAX_WORLD_MOBS)return;
        var players=level.players().stream().filter(NexusEcology::eligible).toList();if(players.isEmpty())return;
        NexusSpawnPools.ensure(level,profile);
        spawnPoolRound(level,profile,players);
    }
    /** Biome tickets are shared with the compiled native tables, including duplicate cohorts. */
    static int spawnPoolRound(ServerLevel level,NexusProfile profile,List<ServerPlayer> players) {
        if(players.isEmpty())return 0;
        int spawned=0,start=Math.floorMod(level.getServer().getTickCount()/NexusEcologyRules.TICK_INTERVAL,players.size());
        for(int p=0;p<players.size()&&spawned<NexusEcologyRules.MAX_SPAWNS_PER_INTERVAL;p++){
            var player=players.get((start+p)%players.size());var random=level.getRandom();
            for(boolean mob:List.of(false,true)){
                if(spawned>=NexusEcologyRules.MAX_SPAWNS_PER_INTERVAL)break;
                NexusSpawnPoolRules.Entry selected=null;Identifier id=null;
                for(int attempt=0;attempt<NexusEcologyRules.POSITION_ATTEMPTS;attempt++){
                    double angle=random.nextDouble()*Math.PI*2,radius=(mob?24:0)+random.nextDouble()*(mob?12:36);
                    var at=new Vec3(player.getX()+Math.cos(angle)*radius,player.getY()+random.nextInt(-6,7),player.getZ()+Math.sin(angle)*radius);
                    var pos=BlockPos.containing(at);if(!level.hasChunkAt(pos))continue;
                    if(mob&&players.stream().anyMatch(other->other.position().distanceToSqr(at)<24*24))continue;
                    var entries=NexusSpawnPools.at(level,profile,pos).stream()
                            .filter(entry->NexusEntitySpawning.isMob(level,Identifier.parse(entry.id()))==mob).toList();
                    if(entries.isEmpty())continue;
                    if(selected==null){
                        double total=0;for(var entry:entries)total+=NexusEntitySpawnRules.chance(entry.id(),mob);
                        double pick=random.nextDouble()*total;selected=entries.getLast();
                        for(var entry:entries){pick-=NexusEntitySpawnRules.chance(entry.id(),mob);if(pick<0){selected=entry;break;}}
                        id=Identifier.parse(selected.id());
                        // Exactly one rarity decision per lane, independent of placement retries.
                        if(!NexusBossSpawns.allow(level,id,random))break;
                    }
                    if(!entries.contains(selected)||!canSpawn(level,id,at))continue;
                    var entity=NexusEntitySpawning.create(level,selected,at,profile);
                    if(entity==null)continue;
                    // Settling can move the mob into another vertical biome. Check its actual position.
                    if(!NexusSpawnPools.at(level,profile,entity.blockPosition()).contains(selected)){
                        NexusEntitySpawning.discardGraph(entity);continue;
                    }
                    if(!NexusEntitySpawning.addManaged(level,entity,id))continue;
                    spawned++;break;
                }
            }
        }
        return spawned;
    }
    /** Same bounded director used by the native fixture; one mob lane and one nonmob lane. */
    static int spawnRound(ServerLevel level,NexusProfile profile,List<ServerPlayer> players,List<Identifier> pool) {
        if(players.isEmpty())return 0;
        var mobs=pool.stream().filter(id->NexusEntitySpawning.isMob(level,id)).toList();
        var objects=pool.stream().filter(id->!NexusEntitySpawning.isMob(level,id)).toList();
        int spawned=0,start=Math.floorMod(level.getServer().getTickCount()/NexusEcologyRules.TICK_INTERVAL,players.size());
        for(int p=0;p<players.size()&&spawned<NexusEcologyRules.MAX_SPAWNS_PER_INTERVAL;p++){
            var player=players.get((start+p)%players.size());var random=level.getRandom();
            for(var lane:List.of(objects,mobs)) {
            if(lane.isEmpty()||spawned>=NexusEcologyRules.MAX_SPAWNS_PER_INTERVAL)continue;
            // Rarity is a relative selection weight, applied exactly once. A selected object
            // receives real placement attempts instead of a second very small chance gate.
            double total=0;for(var id:lane)total+=NexusEntitySpawnRules.chance(id.toString(),NexusEntitySpawning.isMob(level,id));
            double pick=random.nextDouble()*total;var id=lane.getLast();
            for(var candidate:lane){pick-=NexusEntitySpawnRules.chance(candidate.toString(),NexusEntitySpawning.isMob(level,candidate));if(pick<0){id=candidate;break;}}
            boolean mob=NexusEntitySpawning.isMob(level,id);
            // Once per selected lane, before position retries. Lowering a relative
            // weight alone would do nothing in a pool containing only this boss.
            if(!NexusBossSpawns.allow(level,id,random))continue;
            for(int attempt=0;attempt<NexusEcologyRules.POSITION_ATTEMPTS;attempt++){
                double angle=random.nextDouble()*Math.PI*2,radius=(mob?24:0)+random.nextDouble()*(mob?12:36);
                var at=new Vec3(player.getX()+Math.cos(angle)*radius,player.getY()+random.nextInt(-6,7),player.getZ()+Math.sin(angle)*radius);
                if(!level.hasChunkAt(BlockPos.containing(at))||!canSpawn(level,id,at))continue;
                if(mob&&players.stream().anyMatch(other->other.position().distanceToSqr(at)<24*24))continue;
                var entity=NexusEntitySpawning.create(level,id,at,profile);
                if(entity==null)continue;
                if(!NexusEntitySpawning.addManaged(level,entity,id))continue;
                spawned++;break;
            }
            }
        }
        return spawned;
    }
    static boolean eligible(ServerPlayer player){return player.isAlive()&&!player.isRemoved()&&!player.isSpectator();}
}
