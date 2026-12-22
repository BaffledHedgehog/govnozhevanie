package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.minecraft.ChatFormatting;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.storage.TagValueInput;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** One saved-world arrival, native far-portal entry, spawner isolation and item appraisal. */
final class NexusPortalEntryChecks {
    private static final BlockPos SOURCE=new BlockPos(-247798,1,-6364);
    private final ServerLevel destination,source;
    private final long target;
    private final NexusRuntimeProbeAccess manager;
    private final Map<ServerLevel,Map<BlockPos,BlockState>> originals=new IdentityHashMap<>();
    private final Map<ServerLevel,Set<ChunkPos>> tickets=new IdentityHashMap<>();
    private final CompletableFuture<?> loading;
    private final List<String> checks=new ArrayList<>();
    private ServerPlayer actor;
    private NexusWorlds.Endpoint endpoint;
    private int phase;
    NexusPortalEntryChecks(ServerLevel destination,long target){
        this.destination=destination;this.target=target;source=destination.getServer().overworld();
        manager=(NexusRuntimeProbeAccess)(Object)NexusRuntimeProbeAccess.nexus$servers().get(destination.getServer());
        var loads=new ArrayList<CompletableFuture<?>>();
        for(var level:List.of(source,destination,source.getServer().getLevel(Level.NETHER),source.getServer().getLevel(Level.END))){
            var pos=level==source?SOURCE:new BlockPos(8,level.getMaxY()-4,8);
            var chunk=new ChunkPos(pos.getX()>>4,pos.getZ()>>4);
            if(!level.getForceLoadedChunks().contains(chunk.pack())){
                level.getChunkSource().updateChunkForced(chunk,true);
                tickets.computeIfAbsent(level,k->new HashSet<>()).add(chunk);
            }
            loads.add(level.getChunkSource().getChunkFuture(chunk.x(),chunk.z(),ChunkStatus.FULL,true));
        }
        loading=CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new));
    }
    boolean tick(){
        if(!loading.isDone())return false;loading.join();
        if(phase==0){
            quality();
            for(var level:List.of(source,source.getServer().getLevel(Level.NETHER),source.getServer().getLevel(Level.END),destination))
                spawner(level,level==source?SOURCE.offset(4,4,0):new BlockPos(8,level.getMaxY()-4,8));
            for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++)
                set(source,SOURCE.relative(direction,2).relative(direction.getClockWise(),side),Content.NEXUS_PORTAL_FRAME.defaultBlockState()
                    .setValue(EndPortalFrameBlock.FACING,direction.getOpposite()).setValue(EndPortalFrameBlock.HAS_EYE,true));
            for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++)for(int y=0;y<4;y++)set(source,SOURCE.offset(x,y,z),Blocks.AIR.defaultBlockState());
            actor=ProbeActors.create(source,new GameProfile(UUID.randomUUID(),"GV2FarNexus"));
            actor.setPos(SOURCE.getX()+4.5,SOURCE.getY()+1,SOURCE.getZ()+.5);
            endpoint=new NexusWorlds.Endpoint(source.dimension(),SOURCE);
            routes().put(endpoint,target);
            NexusPortals.open(source,SOURCE);
            require(NexusPortals.complete(source,SOURCE)&&NexusPortals.isOpen(source,SOURCE),"far portal has twelve keyed frames and nine native portal cells");
            actor.setPos(SOURCE.getX()+.5,SOURCE.getY()+.5,SOURCE.getZ()+.5);
            require(!NexusPortals.waitingForExit(actor),"player entering after activation is not latched as an activation occupant");
            actor.getInventory().setItem(0,new ItemStack(Items.DIAMOND,3));
            // Model a client which has acknowledged the currently published registry.
            NexusWorlds.configuration(source.getServer(),actor.getUUID());
            for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++){
                var at=SOURCE.offset(x,0,z);
                require(NexusWorlds.hasRoute(source,at),"far portal interior route found at "+at);
                require(((EndPortalBlock)Blocks.END_PORTAL).getPortalDestination(source,actor,at)==null,"entry is asynchronous");
            }
            phase=1;return false;
        }
        if(actor.level()!=destination)return false;
        require(actor.getInventory().getItem(0).is(Items.DIAMOND)&&actor.getInventory().getItem(0).getCount()==3,"far native player teleport preserves inventory");
        var below=destination.getBlockState(actor.blockPosition().below());
        require(!below.getCollisionShape(destination,actor.blockPosition().below()).isEmpty(),"far portal arrives over generated ground");
        var packet=ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(actor));
        var name=packet.entries().getFirst().displayName();
        require(name!=null&&TextColor.fromLegacyFormat(ChatFormatting.GREEN).equals(name.getStyle().getColor()),"native TAB initial packet uses lime for Nexus player");
        checks.add("saved destination accepts native ServerPlayer entry from all nine far portal cells at -247798 1 -6364; generated ground, preserved inventory and lime TAB name");
        return true;
    }
    List<String> checks(){return checks;}
    @SuppressWarnings("unchecked") private Map<NexusWorlds.Endpoint,Long> routes(){return (Map<NexusWorlds.Endpoint,Long>)(Map<?,?>)manager.nexus$routes();}
    private void spawner(ServerLevel level,BlockPos at){
        set(level,at,Blocks.SPAWNER.defaultBlockState());
        var block=(SpawnerBlockEntity)level.getBlockEntity(at);var spawner=block.getSpawner();
        spawner.setEntityId(EntityTypes.SKELETON,level,level.getRandom(),at);
        spawner.serverTick(level,at);
        var saved=block.saveWithoutMetadata(level.registryAccess());
        var data=saved.getCompoundOrEmpty("SpawnData").getCompoundOrEmpty("entity");
        if(NexusProfile.isNexus(level.dimension())){
            require(data.contains(NexusEntitySpawning.SPAWNER_TYPE),"Nexus native spawner still gets its own managed pool");
            ((NexusSpawnerAccess)spawner).gv2$preserveSilverfish(level,at);
            spawner.serverTick(level,at);
            data=block.saveWithoutMetadata(level.registryAccess()).getCompoundOrEmpty("SpawnData").getCompoundOrEmpty("entity");
            require(data.getStringOr("id","").equals("minecraft:silverfish")&&!data.contains(NexusEntitySpawning.SPAWNER_TYPE),"protected portal-room silverfish remains native");
        }else{
            require(!data.contains(NexusEntitySpawning.SPAWNER_TYPE),"ordinary dimension has no Nexus spawner payload");
            require(BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.Identifier.parse(data.getStringOr("id",""))).orElseThrow().value().create(level,EntitySpawnReason.SPAWNER) instanceof Mob,"ordinary spawner only contains a native mob");
            // Replay the saved corruption from the previous release, then a second load.
            if(level==source){
                saved.putBoolean("gv2_decay_checked",true);saved.putBoolean("gv2_decay_unrestricted",true);
                data=new CompoundTag();data.putString("id","minecraft:arrow");
                data.putString(NexusEntitySpawning.SPAWNER_TYPE,"minecraft:arrow");data.putLong(NexusEntitySpawning.SPAWNER_SEED,123);
                saved.getCompoundOrEmpty("SpawnData").put("entity",data);
                var copy=new SpawnerBlockEntity(at,Blocks.SPAWNER.defaultBlockState());copy.setLevel(level);
                copy.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),saved));
                copy.getSpawner().serverTick(level,at);
                var repaired=copy.saveWithoutMetadata(level.registryAccess());
                require(!repaired.getCompoundOrEmpty("SpawnData").getCompoundOrEmpty("entity").contains(NexusEntitySpawning.SPAWNER_TYPE),"saved far-Overworld Nexus payload migrated to native mob");
                copy.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),repaired));
                copy.getSpawner().serverTick(level,at);
                require(copy.saveWithoutMetadata(level.registryAccess()).getCompoundOrEmpty("SpawnData").equals(repaired.getCompoundOrEmpty("SpawnData")),"ordinary repaired pool is stable after reload");
            }
        }
        checks.add("native spawner isolation/migration: "+level.dimension().identifier());
    }
    private void quality(){
        var hoe=new ItemStack(Items.DIAMOND_HOE);
        var attrs=hoe.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY);
        hoe.set(DataComponents.ATTRIBUTE_MODIFIERS,attrs.withModifierAdded(Attributes.BLOCK_BREAK_SPEED,
                new AttributeModifier(Govnoshevanie2.id("artifact/mining-check"),800,AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.MAINHAND));
        hoe.set(DataComponents.MAX_DAMAGE,2_000_000);
        double quality=NexusArtifacts.appraisedQuality(hoe,source.getServer());
        require(quality>40,"800 universal mining speed plus two million durability cannot appraise as quality9: "+quality);
        var stronger=hoe.copy();stronger.set(DataComponents.ATTRIBUTE_MODIFIERS,attrs.withModifierAdded(Attributes.BLOCK_BREAK_SPEED,
                new AttributeModifier(Govnoshevanie2.id("artifact/mining-check"),1000,AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.MAINHAND));
        require(NexusArtifacts.appraisedQuality(stronger,source.getServer())>quality+8,"higher usable native mining appraisal grows without logarithmic compression");
        var tool=new ItemStack(Items.DIAMOND_HOE);var old=tool.get(DataComponents.TOOL);
        tool.set(DataComponents.TOOL,new Tool(old.rules(),801,old.damagePerBlock(),old.canDestroyBlocksInCreative()));
        require(NexusArtifacts.appraisedQuality(tool,source.getServer())>=40,"native default mining speed component also receives practical appraisal");
        var fasterTool=tool.copy();fasterTool.set(DataComponents.TOOL,new Tool(old.rules(),1601,old.damagePerBlock(),old.canDestroyBlocksInCreative()));
        require(NexusArtifacts.appraisedQuality(fasterTool,source.getServer())>NexusArtifacts.appraisedQuality(tool,source.getServer())+30,"native tool speed appraisal has no artificial quality cap");
        var inactive=hoe.copy();inactive.set(DataComponents.ATTRIBUTE_MODIFIERS,attrs.withModifierAdded(Attributes.BLOCK_BREAK_SPEED,
                new AttributeModifier(Govnoshevanie2.id("artifact/mining-check"),800,AttributeModifier.Operation.ADD_VALUE),EquipmentSlotGroup.CHEST));
        require(NexusArtifacts.appraisedQuality(inactive,source.getServer())<quality/2,"unwearable chest-only mining modifier does not inflate appraisal");
        require(NexusItemComponentGenerator.practicalQuality(new ItemStack(Items.DIAMOND_HOE))==0,"ordinary tool stats are not valued as relic bonuses");
        checks.add("native hoe appraisal: +800 all-block mining and 2000000 durability = "+quality+"; +1000 grows, uncapped tool speed component covered, inactive slot excluded, ordinary baseline zero");
    }
    private void set(ServerLevel level,BlockPos pos,BlockState state){
        var map=originals.computeIfAbsent(level,k->new LinkedHashMap<>());
        if(!map.containsKey(pos)){require(level.getBlockEntity(pos)==null,"test footprint must not overwrite an existing block entity");map.put(pos.immutable(),level.getBlockState(pos));}
        level.setBlock(pos,state,2);
    }
    void close(){
        if(actor!=null){NexusWorlds.configurationDisconnected(source.getServer(),actor.getUUID());actor.discard();}
        if(endpoint!=null)routes().remove(endpoint);
        originals.forEach((level,map)->map.forEach((pos,state)->level.setBlock(pos,state,2)));
        tickets.forEach((level,chunks)->chunks.forEach(chunk->level.getChunkSource().updateChunkForced(chunk,false)));
    }
    private static void require(boolean good,String message){if(!good)throw new AssertionError(message);}
}
