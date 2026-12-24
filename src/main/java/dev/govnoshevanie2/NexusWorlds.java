package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.clock.ClockState;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import java.util.logging.Logger;
import static dev.govnoshevanie2.NexusJson.*;

/** Persistent portal branches and lazily opened native worlds. Mutations run on the server thread. */
public final class NexusWorlds {
    private static final Logger LOG=Logger.getLogger("Govnoshevanie2");
    private static final Map<MinecraftServer,NexusWorlds> SERVERS=new IdentityHashMap<>();
    private static final Map<UUID,Long> CLIENT_VERSIONS=new java.util.concurrent.ConcurrentHashMap<>();
    private static final Set<UUID> CONFIGURING=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final MinecraftServer server; private final Path file;
    private long nextId=1;
    private final Set<Long> usedSeeds=new HashSet<>();
    private final net.minecraft.util.RandomSource seeds=net.minecraft.util.RandomSource.create();
    private final LinkedHashMap<Long,World> worlds=new LinkedHashMap<>();
    // Retired local-reset catalogues keep carried items decodable without reopening old worlds.
    private final JsonArray registryOnly=new JsonArray();
    private final LinkedHashMap<Long,World> loaded=new LinkedHashMap<>();
    private final Map<Endpoint,Long> routes=new LinkedHashMap<>();
    private final Map<Long,Endpoint> entrances=new HashMap<>();
    private record RouteChunk(ResourceKey<Level> dimension,long chunk){}
    private final Map<RouteChunk,Set<Endpoint>> routeChunks=new HashMap<>();
    private final ArrayDeque<Endpoint> activations=new ArrayDeque<>();
    private final Map<UUID,Pending> pending=new HashMap<>();
    private final Set<UUID> pendingEntities=new HashSet<>();
    record Endpoint(ResourceKey<Level> dimension,BlockPos center) {
        Endpoint{center=center.immutable();}
        JsonObject json(){return object("dimension",dimension.identifier().toString(),"center",center.asLong());}
        static Endpoint read(JsonObject j){return new Endpoint(ResourceKey.create(Registries.DIMENSION,Identifier.parse(j.get("dimension").getAsString())),BlockPos.of(j.get("center").getAsLong()));}
    }
    public static final class World {
        final NexusProfile profile;final JsonArray definitions;final Endpoint home;
        long clockServerTick,lastUsed;ClockState clock;NexusServerLevel level;boolean arrival;
        BlockPos landing;java.util.concurrent.CompletableFuture<BlockPos> preparing;
        World(NexusProfile p,JsonArray definitions,Endpoint home){profile=p;this.definitions=definitions;this.home=home;}
    }
    record Pending(long target,float yaw,float pitch){}
    private NexusWorlds(MinecraftServer server){this.server=server;file=server.getWorldPath(LevelResource.ROOT).resolve("gv2_nexus/chains.json");}
    public static void initialize(){
        Registry.register(net.minecraft.core.registries.BuiltInRegistries.DENSITY_FUNCTION_TYPE,Govnoshevanie2.id("nexus_terrain"),NexusTerrainDensity.CODEC);
        Registry.register(net.minecraft.core.registries.BuiltInRegistries.DENSITY_FUNCTION_TYPE,Govnoshevanie2.id("nexus_atlas"),NexusAtlasDensity.CODEC);
        Registry.register(net.minecraft.core.registries.BuiltInRegistries.MATERIAL_RULE_TYPE,Govnoshevanie2.id("nexus_strata"),NexusStrataRule.CODEC);
        Registry.register(net.minecraft.core.registries.BuiltInRegistries.STRUCTURE_TYPE,Govnoshevanie2.id("nexus_cluster"),NexusClusterStructure.TYPE);
        Registry.register(net.minecraft.core.registries.BuiltInRegistries.BIOME_SOURCE,Govnoshevanie2.id("nexus"),NexusBiomeSource.CODEC);
        NexusArrival.initialize();
        NexusClientRegistrySync.initialize();
        NexusMobLanding.initialize();
        NexusCreakings.initialize();
        NexusItemActions.initialize();
        ServerLifecycleEvents.SERVER_STARTED.register(server->{var state=new NexusWorlds(server);SERVERS.put(server,state);state.read();});
        ServerTickEvents.END_SERVER_TICK.register(server->{var s=SERVERS.get(server);if(s!=null){s.tick();NexusPortals.tick(server);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{var s=SERVERS.get(server);if(s!=null)s.save();});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{SERVERS.remove(server);CLIENT_VERSIONS.clear();CONFIGURING.clear();NexusClientRegistrySync.clear(server);NexusRegistries.clear(server);NexusPrograms.clear(server);NexusItemActions.clear(server);NexusPortals.clear();});
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (!success) return;
            var state = SERVERS.get(server);
            if (state != null) state.rebaseReloadableRegistries();
        });
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{
            var s=SERVERS.get(server);if(s==null)return;var player=handler.player;CONFIGURING.remove(player.getUUID());
            if(!CLIENT_VERSIONS.containsKey(player.getUUID()))CLIENT_VERSIONS.put(player.getUUID(),NexusRegistries.version(server));
            NexusClientRegistrySync.joined(player);
            NexusAdvancements.awardFirstEntry(player);
            var p=s.pending.get(player.getUUID());if(p!=null)server.execute(()->s.finishTeleport(player,p));
        });
        // Reconfiguration briefly removes the old ServerPlayer; keep its pending destination.
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{
            var id=handler.player.getUUID();
            if(!CONFIGURING.contains(id)){
                CLIENT_VERSIONS.remove(id);NexusClientRegistrySync.disconnected(server,id);var s=SERVERS.get(server);if(s!=null)s.pending.remove(id);
            }
        });
        NexusPortals.initialize();
    }
    public static void configuration(MinecraftServer server,UUID player){configurationSnapshot(server,player,server.registryAccess());}
    /** Pins the exact layers retained by native SynchronizeRegistriesTask, even if another world opens later. */
    public static void configurationSnapshot(MinecraftServer server,UUID player,RegistryAccess access){CONFIGURING.add(player);CLIENT_VERSIONS.put(player,NexusRegistries.version(server));NexusClientRegistrySync.configuration(server,player,access);}
    static void queuedConfiguration(UUID player){CONFIGURING.add(player);}
    static void cancelQueuedConfiguration(MinecraftServer server,UUID player){
        CONFIGURING.remove(player);CLIENT_VERSIONS.remove(player);
        var state=SERVERS.get(server);if(state!=null)state.pending.remove(player);
    }
    static boolean configuring(UUID player){return CONFIGURING.contains(player);}
    public static void configurationDisconnected(MinecraftServer server,UUID player){CONFIGURING.remove(player);CLIENT_VERSIONS.remove(player);NexusClientRegistrySync.disconnected(server,player);server.execute(()->{var state=SERVERS.get(server);if(state!=null)state.pending.remove(player);});}
    private static void resynchronize(ServerPlayer player){
        NexusClientRegistrySync.request(player);
    }
    public static NexusProfile profile(ServerLevel level){return level instanceof NexusServerLevel nexus?nexus.nexusProfile():PhantomTerrainSampler.nexusProfile(level);}
    /** Saved item provenance lookup only; never restores a level or loads chunks. */
    static NexusProfile itemProfile(MinecraftServer server,net.minecraft.resources.Identifier key){
        var state=SERVERS.get(server);
        if(state==null||key==null||!key.getNamespace().equals(Govnoshevanie2.ID))return null;
        var parts=key.getPath().split("/",3);
        if(parts.length<3||!parts[0].equals("nexus"))return null;
        try{var world=state.worlds.get(Long.parseUnsignedLong(parts[1],36));return world==null?null:world.profile;}
        catch(NumberFormatException ignored){return null;}
    }
    /** Catalogue keys for login/suggestions only; never opens or generates a level. */
    public static Set<ResourceKey<Level>> dimensionKeys(MinecraftServer server, Set<ResourceKey<Level>> loadedKeys) {
        var state=SERVERS.get(server);
        if(state==null||state.worlds.isEmpty())return loadedKeys;
        var keys=new LinkedHashSet<>(loadedKeys);
        for(var world:state.worlds.values())keys.add(world.profile.dimension());
        // registryOnly contains retired worlds kept solely to decode old items.
        return Collections.unmodifiableSet(keys);
    }
    public static ServerLevel restoreLevel(MinecraftServer server,ResourceKey<Level> key){
        if(!NexusProfile.isNexus(key))return null;var s=SERVERS.get(server);if(s==null)return null;
        var w=s.byDimension(key);return w==null?null:s.open(w);
    }
    private World byDimension(ResourceKey<Level> key){
        if(!NexusProfile.isNexus(key))return null;String[] pieces=key.identifier().getPath().split("/");
        try{return pieces.length==3?worlds.get(Long.parseUnsignedLong(pieces[1],36)):null;}catch(NumberFormatException e){return null;}
    }
    static void activate(ServerLevel level,BlockPos center){
        var s=SERVERS.get(level.getServer());if(s==null)return;var e=new Endpoint(level.dimension(),center);
        if(!s.activations.contains(e)&&s.activations.size()<32)s.activations.add(e);
    }
    private void tick(){
        long now=server.overworld().getGameTime();
        if(server.getTickCount()%20==0)unloadIdle(now);
        if(server.getTickCount()%1200==0&&!loaded.isEmpty())save();
        if(activations.isEmpty()||!CONFIGURING.isEmpty())return;var e=activations.remove();var source=server.getLevel(e.dimension);
        if(source==null||!NexusPortals.complete(source,e.center))return;
        try {
            reserve(e.dimension,e.center);
            NexusPortals.open(source,e.center);
        } catch(RuntimeException error){LOG.severe("Nexus activation failed at "+e+": "+error);}
    }
    private World reserve(ResourceKey<Level> dimension,BlockPos center){
        var endpoint=new Endpoint(dimension,center);
        Long known=routes.get(endpoint);if(known!=null&&known!=0)return worlds.get(known);
        World parent=byDimension(dimension);
        if(NexusProfile.isNexus(dimension)&&parent==null)throw new IllegalStateException("Unknown Nexus parent "+dimension.identifier());
        int depth=parent==null?0:Math.incrementExact(parent.profile.depth());
        long id=nextId;long after=Math.incrementExact(id);
        if(id<=0||worlds.containsKey(id))throw new IllegalStateException("Invalid Nexus world ID "+id);
        long seed;do{seed=seeds.nextLong();}while(usedSeeds.contains(seed));
        var profile=NexusProfile.create(id,seed,parent==null?id:parent.profile.root(),depth);
        // The endpoint is the complete identity; another portal in the same parent
        // reserves another child. Reopening this endpoint always keeps its child.
        var world=new World(profile,new JsonArray(),parent==null?endpoint:parent.home);
        nextId=after;usedSeeds.add(seed);worlds.put(id,world);routes.put(endpoint,id);
        // Publishing registries is deferred until actual entry, never last-key insertion.
        try{save();}catch(RuntimeException failure){
            if(known==null)routes.remove(endpoint);else routes.put(endpoint,known);
            worlds.remove(id);usedSeeds.remove(seed);nextId=id;throw failure;
        }
        entrances.put(id,endpoint);indexRoute(endpoint);return world;
    }
    private void rebaseReloadableRegistries() {
        var batch = NexusRegistries.beginReloadRebase(server);
        batch.seal(Registries.ENCHANTMENT);
        for(World world:worlds.values())if(!world.definitions.isEmpty())NexusStructureTags.bind(batch,world.profile,world.definitions);
        // Exploration-map loot decodes structure tags through this provisional snapshot.
        batch.seal(Registries.STRUCTURE);
        for (World world : worlds.values()) {
            for (JsonElement element : world.definitions) {
                JsonObject definition = element.getAsJsonObject();
                if (!Registries.LOOT_TABLE.identifier().toString().equals(definition.get("registry").getAsString())) continue;
                var id = Identifier.parse(definition.get("id").getAsString());
                var key = ResourceKey.create(Registries.LOOT_TABLE, id);
                var table = NexusJson.decode(net.minecraft.world.level.storage.loot.LootTable.DIRECT_CODEC,
                        definition.get("value"), batch.provisionalAccess());
                batch.edit(Registries.LOOT_TABLE).register(key, table, RegistrationInfo.BUILT_IN);
            }
        }
        batch.finish();
        if (!worlds.isEmpty()) {
            for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) resynchronize(player);
        }
    }
    private NexusServerLevel open(World w){
        if(w.level!=null)return w.level;
        if(w.definitions.isEmpty()){
            var compiled=NexusCompiler.compile(server,w.profile,null);w.definitions.addAll(compiled.definitions());save();
            // Only the entrant synchronizes now. Outgoing registry-dependent data is guarded
            // per recipient; unrelated players keep their current connection/world state.
        }
        var access=server.registryAccess();var p=w.profile;
        for(var e:w.definitions){var definition=e.getAsJsonObject();if(definition.get("registry").getAsString().equals("govnoshevanie2:template"))
            NexusTemplates.publish(server,Identifier.parse(definition.get("id").getAsString()),NexusTemplates.decode(definition.get("value").getAsString()));}
        long now=server.overworld().getGameTime();
        if(w.clock!=null&&w.clockServerTick>0&&!w.clock.paused()){
            long elapsed=Math.max(0,now-w.clockServerTick);double advance=elapsed*(double)w.clock.rate()+w.clock.partialTick();
            w.clock=new ClockState(w.clock.totalTicks()+(long)advance,(float)(advance-Math.floor(advance)),w.clock.rate(),false);
        }
        w.lastUsed=now;
        var holders=new ArrayList<Holder<net.minecraft.world.level.biome.Biome>>();
        // Native placement filters compare biome holder identity. Other profiles
        // publish copied registries, while this world's saved structures retain
        // their original direct biome holders. Match that palette when reopening.
        var structurePalette=new HashMap<ResourceKey<net.minecraft.world.level.biome.Biome>,Holder<net.minecraft.world.level.biome.Biome>>();
        var structureRegistry=access.lookupOrThrow(Registries.STRUCTURE);
        for(var element:w.definitions){var definition=element.getAsJsonObject();
            if(!definition.get("registry").getAsString().equals(Registries.STRUCTURE.identifier().toString()))continue;
            structureRegistry.get(Identifier.parse(definition.get("id").getAsString())).ifPresent(structure->structure.value().biomes()
                    .forEach(biome->biome.unwrapKey().ifPresent(key->structurePalette.putIfAbsent(key,biome))));
        }
        for(int i=0;i<p.biomeCount();i++){
            var key=ResourceKey.create(Registries.BIOME,p.key("biome/"+i));
            holders.add(structurePalette.containsKey(key)?structurePalette.get(key):access.lookupOrThrow(Registries.BIOME).getOrThrow(key));
        }
        var source=new NexusBiomeSource(holders,p.seed(),p.strongholdSpacing(),p.strongholdSeparation(),p.strongholdSalt(),p.portalBiome(),p.gatewaySpacing(),p.gatewaySalt(),NexusCompiler.savedTerrain(w.definitions),NexusCompiler.savedAtlas(w.definitions),p.generatorVersion()<3||NexusSourceSelection.legacyGeometry(p.seed()));
        var generator=new NoiseBasedChunkGenerator(source,access.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(ResourceKey.create(Registries.NOISE_SETTINGS,p.key("terrain"))));
        var stem=new LevelStem(access.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE,p.key("type"))),generator);
        var original=(PrimaryLevelData)server.getWorldData();
        var data=new PrimaryLevelData(original.getLevelSettings(),PrimaryLevelData.SpecialWorldProperty.NONE,com.mojang.serialization.Lifecycle.stable());
        data.setGameTime(server.overworld().getGameTime());
        var level=new NexusServerLevel(server,((dev.govnoshevanie2.mixin.MinecraftServerRegistriesAccessor)server).nexus$getStorage(),data,p,stem,w.clock);
        level.getChunkSource().setViewDistance(server.getPlayerList().getViewDistance());
        level.getChunkSource().setSimulationDistance(server.getPlayerList().getSimulationDistance());
        w.level=level;loaded.put(p.id(),w);((dev.govnoshevanie2.mixin.MinecraftServerRegistriesAccessor)server).nexus$getLevels().put(p.dimension(),level);
        ServerLevelEvents.LOAD.invoker().onLevelLoad(server,level);
        return level;
    }
    public static boolean hasRoute(ServerLevel level,BlockPos pos){var s=SERVERS.get(level.getServer());return s!=null&&s.routeAt(level.dimension(),pos)!=null;}
    public static boolean pendingRoute(ServerLevel level,BlockPos pos){var s=SERVERS.get(level.getServer());Long id=s==null?null:s.routeAt(level.dimension(),pos);return id!=null&&id==0;}
    private Long routeAt(ResourceKey<Level> key,BlockPos pos){for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++){var id=routes.get(new Endpoint(key,pos.offset(x,0,z)));if(id!=null)return id;}return null;}
    public static TeleportTransition destination(ServerLevel source,net.minecraft.world.entity.Entity entity,BlockPos pos){
        var s=SERVERS.get(source.getServer());if(s==null)return null;Long id=s.routeAt(source.dimension(),pos);if(id==null)return null;
        if(NexusPortals.waitingForExit(entity))return null;
        var w=s.worlds.get(id);if(w==null)return null;
        if(entity instanceof ServerPlayer player){s.travel(player,w);return null;}
        // All arrivals, including item carts/mobs, warm and inspect the surface asynchronously.
        if(s.pendingEntities.add(entity.getUUID()))s.prepare(w).whenComplete((arrival,error)->source.getServer().execute(()->{
            s.pendingEntities.remove(entity.getUUID());if(error!=null||entity.isRemoved())return;
            entity.teleport(new TeleportTransition(s.open(w),Vec3.atBottomCenterOf(arrival),Vec3.ZERO,entity.getYRot(),entity.getXRot(),TeleportTransition.PLACE_PORTAL_TICKET));
        }));return null;
    }
    private void travel(ServerPlayer player,World w){
        if(pending.containsKey(player.getUUID()))return;
        var intent=new Pending(w.profile.id(),player.getYRot(),player.getXRot());pending.put(player.getUUID(),intent);
        prepare(w).whenComplete((position,error)->server.execute(()->{
            if(error!=null){pending.remove(player.getUUID());LOG.warning("Nexus arrival failed: "+error);return;}
            if(!available(player))return;
            if(CLIENT_VERSIONS.getOrDefault(player.getUUID(),-1L)!=NexusRegistries.version(server))resynchronize(player);
            else teleportAt(player,intent,position);
        }));
    }
    private void finishTeleport(ServerPlayer player,Pending intent){
        var w=worlds.get(intent.target);if(w==null)return;
        prepare(w).whenComplete((position,error)->server.execute(()->{
            if(error!=null){pending.remove(player.getUUID());LOG.warning("Nexus arrival failed: "+error);return;}
            if(!available(player))return;
            if(CLIENT_VERSIONS.getOrDefault(player.getUUID(),-1L)!=NexusRegistries.version(server))resynchronize(player);
            else teleportAt(player,intent,position);
        }));
    }
    private boolean available(ServerPlayer player){
        if(player.connection!=null&&!player.isRemoved()&&player.isAlive())return true;
        if(!CONFIGURING.contains(player.getUUID()))pending.remove(player.getUUID());
        return false;
    }
    private void teleportAt(ServerPlayer player,Pending intent,BlockPos position){
        var level=open(worlds.get(intent.target));pending.remove(player.getUUID());
        player.teleport(new TeleportTransition(level,Vec3.atBottomCenterOf(position),Vec3.ZERO,intent.yaw,intent.pitch,TeleportTransition.PLACE_PORTAL_TICKET));
        NexusAdvancements.awardFirstEntry(player);
        player.connection.send(level.clockManager().createFullSyncPacket());
    }
    private java.util.concurrent.CompletableFuture<BlockPos> prepare(World w){
        if(w.preparing!=null)return w.preparing;
        java.util.concurrent.CompletableFuture<BlockPos> result;
        try{result=NexusArrival.find(open(w),w.profile,NexusCompiler.savedTerrain(w.definitions),w.landing,w.arrival);}
        catch(RuntimeException failure){result=java.util.concurrent.CompletableFuture.failedFuture(failure);}
        w.preparing=result;
        result.whenComplete((position,error)->{
            w.preparing=null;
            if(error==null&&(!w.arrival||!position.equals(w.landing))){w.landing=position;w.arrival=true;save();}
        });return result;
    }
    private Endpoint gatewayExit(World world){
        var entrance=entrances.get(world.profile.id());
        if(entrance==null)return world.profile.depth()==0?world.home:null;
        if(NexusProfile.isNexus(entrance.dimension))return entrance;
        return entrance.dimension.equals(Level.OVERWORLD)?entrance:new Endpoint(Level.OVERWORLD,server.overworld().getRespawnData().pos());
    }
    public static TeleportTransition returnToParent(ServerLevel source,net.minecraft.world.entity.Entity entity){
        var state=SERVERS.get(source.getServer());if(state==null)return null;
        var world=state.byDimension(source.dimension());if(world==null)return null;
        var exit=state.gatewayExit(world);if(exit==null||!state.pendingEntities.add(entity.getUUID()))return null;
        final ServerLevel target;
        try{
            target=source.getServer().getLevel(exit.dimension);
            if(target==null)throw new IllegalStateException("Nexus gateway parent unavailable: "+exit.dimension.identifier());
            NexusArrival.findNear(target,exit.center).whenComplete((position,error)->source.getServer().execute(()->{
                state.pendingEntities.remove(entity.getUUID());
                if(error!=null){LOG.warning("Nexus gateway arrival failed: "+error);return;}
                if(entity.isRemoved()||!entity.isAlive()||entity.level()!=source)return;
                entity.resetFallDistance();
                entity.teleport(new TeleportTransition(target,Vec3.atBottomCenterOf(position),Vec3.ZERO,entity.getYRot(),entity.getXRot(),
                        TeleportTransition.PLAY_PORTAL_SOUND.then(TeleportTransition.PLACE_PORTAL_TICKET)));
            }));
        }catch(RuntimeException failure){state.pendingEntities.remove(entity.getUUID());LOG.warning("Nexus gateway arrival failed: "+failure);}
        return null;
    }
    private void unloadIdle(long now){
        var iterator=loaded.entrySet().iterator();
        while(iterator.hasNext()){
            var w=iterator.next().getValue();var level=w.level;
            if(!level.players().isEmpty()){w.lastUsed=now;continue;}
            if(now-w.lastUsed<1200&&loaded.size()<=3||level.getChunkSource().hasActiveTickets()
                    ||pending.values().stream().anyMatch(p->p.target==w.profile.id()))continue;
            w.clock=level.nexusClockState();w.clockServerTick=now;level.save(null,true,false);
            ServerLevelEvents.UNLOAD.invoker().onLevelUnload(server,level);
            try{level.close();}catch(IOException e){throw new IllegalStateException("Could not close idle Nexus world",e);}
            ((dev.govnoshevanie2.mixin.MinecraftServerRegistriesAccessor)server).nexus$getLevels().remove(w.profile.dimension());
            for(var e:w.definitions){var j=e.getAsJsonObject();if(j.get("registry").getAsString().equals("govnoshevanie2:template"))
                server.getStructureTemplateManager().remove(Identifier.parse(j.get("id").getAsString()));}
            w.level=null;iterator.remove();save();break;
        }
    }
    private void indexRoute(Endpoint endpoint){
        int x0=(endpoint.center.getX()-2)>>4,x1=(endpoint.center.getX()+2)>>4,z0=(endpoint.center.getZ()-2)>>4,z1=(endpoint.center.getZ()+2)>>4;
        for(int z=z0;z<=z1;z++)for(int x=x0;x<=x1;x++)routeChunks.computeIfAbsent(new RouteChunk(endpoint.dimension,new ChunkPos(x,z).pack()),k->new HashSet<>()).add(endpoint);
    }
    public static void portalChunkLoaded(ServerLevel level,net.minecraft.world.level.chunk.LevelChunk chunk){
        var state=SERVERS.get(level.getServer());if(state==null)return;
        var endpoints=state.routeChunks.get(new RouteChunk(level.dimension(),chunk.getPos().pack()));if(endpoints==null)return;
        // C2ME invokes CHUNK_LOAD before its FULL future is completed. Never read world
        // blocks from that callback: doing so can synchronously wait on the same future.
        for(var endpoint:endpoints)activate(level,endpoint.center);
    }
    private void save(){
        var root=object("version",1,"next_id",nextId);var list=new JsonArray();
        for(var archived:registryOnly)list.add(archived);
        for(var w:worlds.values()){
            if(w.level!=null){w.clock=w.level.nexusClockState();w.clockServerTick=server.overworld().getGameTime();}
            var j=object("profile",w.profile.json(),"definitions",w.definitions,"home",w.home.json(),"arrival",w.arrival,"clock_server_tick",w.clockServerTick);
            if(w.landing!=null)j.addProperty("arrival_pos",w.landing.asLong());
            if(w.clock!=null)j.add("clock",ClockState.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE,w.clock).getOrThrow());list.add(j);
        }
        root.add("worlds",list);var links=new JsonArray();routes.forEach((key,id)->links.add(object("source",key.json(),"target",id)));root.add("routes",links);
        try{Files.createDirectories(file.getParent());var temp=file.resolveSibling("chains.json.tmp");
            // The catalogue can be tens of megabytes. Stream it instead of retaining a full
            // StringBuilder, result String and UTF-8 byte array at the same time.
            try(var writer=Files.newBufferedWriter(temp,java.nio.charset.StandardCharsets.UTF_8)){
                new GsonBuilder().setPrettyPrinting().create().toJson(root,writer);
            }
            try{Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);}
        }catch(IOException|JsonIOException e){throw new IllegalStateException("Could not save Nexus chains",e);}
    }
    private void read(){
        if(!Files.exists(file))return;
        try{
            JsonObject root;
            // A migration can atomically replace this file below. Close the input
            // first; Windows does not permit replacing an open save file.
            try(var reader=Files.newBufferedReader(file,java.nio.charset.StandardCharsets.UTF_8)){
                root=JsonParser.parseReader(reader).getAsJsonObject();
            }
            if(root.get("version").getAsInt()!=1)throw new IllegalStateException("Unknown Nexus save version");
            nextId=root.get("next_id").getAsLong();boolean migrated=false;
            for(var e:root.getAsJsonArray("worlds")){
                var j=e.getAsJsonObject();var p=NexusProfile.read(j.getAsJsonObject("profile"));
                var definitions=j.getAsJsonArray("definitions");
                if(!definitions.isEmpty()){
                    migrated|=NexusSpecialMobs.rewriteEntityLootDefinitions(p,definitions)>0;
                    migrated|=NexusRewardDefinitions.migrate(p,definitions);
                    var compiled=NexusCompiler.compile(server,p,definitions);
                    migrated|=!definitions.equals(compiled.definitions());
                    definitions=compiled.definitions();
                }
                usedSeeds.add(p.seed());
                if(j.has("registry_only")&&j.get("registry_only").getAsBoolean()){
                    var archived=j.deepCopy();archived.add("definitions",definitions);registryOnly.add(archived);continue;
                }
                var w=new World(p,definitions,Endpoint.read(j.getAsJsonObject("home")));w.arrival=j.get("arrival").getAsBoolean();w.clockServerTick=j.has("clock_server_tick")?j.get("clock_server_tick").getAsLong():0;
                if(j.has("arrival_pos"))w.landing=BlockPos.of(j.get("arrival_pos").getAsLong());
                if(j.has("clock"))w.clock=ClockState.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE,j.get("clock")).getOrThrow();worlds.put(p.id(),w);
            }
            for(var e:root.getAsJsonArray("routes")){var j=e.getAsJsonObject();var endpoint=Endpoint.read(j.getAsJsonObject("source"));long target=j.get("target").getAsLong();routes.put(endpoint,target);entrances.putIfAbsent(target,endpoint);indexRoute(endpoint);}
            var levels=((dev.govnoshevanie2.mixin.MinecraftServerRegistriesAccessor)server).nexus$getLevels();
            for(var endpoint:routes.keySet()){var level=levels.get(endpoint.dimension);
                if(level!=null&&level.getChunkSource().getChunkNow(endpoint.center.getX()>>4,endpoint.center.getZ()>>4)!=null)activate(level,endpoint.center);}
            if(migrated)save();
        }catch(IOException|RuntimeException e){throw new IllegalStateException("Could not restore Nexus worlds",e);}
    }
}
