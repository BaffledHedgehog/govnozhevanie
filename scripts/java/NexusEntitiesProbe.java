package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Serial, console-only native entity/ability fixture. No fake player or OS/client input. */
public final class NexusEntitiesProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();
    private final List<Entity> owned=new ArrayList<>();
    private final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    private final Map<ChunkPos,Boolean> forced=new LinkedHashMap<>();
    private final List<CompletableFuture<?>> loads=new ArrayList<>();
    private final Set<UUID> preexisting=new HashSet<>();
    private ServerLevel level;private Vec3 origin;private NexusProfile profile;
    private int age,phase,wait;private boolean finished,patchOwned;private long chainTick;
    private ItemEntity expiring;private final List<EndCrystal> crystals=new ArrayList<>();
    private Throwable deferredFailure;

    @Override public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished||++age<80)return;
        try{
            if(level==null){
                level=server.overworld();profile=NexusProfile.create(823711,0x4e45584d4f42534cL,823711,4);
                var spawn=level.getRespawnData().pos();int cx=spawn.getX()>>4,cz=spawn.getZ()>>4;
                origin=new Vec3(cx*16+8.5,220,cz*16+8.5);
                for(int z=cz-1;z<=cz+1;z++)for(int x=cx-1;x<=cx+1;x++){
                    var chunk=new ChunkPos(x,z);forced.put(chunk,level.getForceLoadedChunks().contains(chunk.pack()));
                    level.getChunkSource().updateChunkForced(chunk,true);
                    loads.add(level.getChunkSource().getChunkFuture(x,z,ChunkStatus.FULL,true));
                }
                return;
            }
            if(loads.stream().anyMatch(f->!f.isDone()))return;
            if(phase==3){if(level.getGameTime()-chainTick>=8)finish(deferredFailure);return;}
            if(phase==0){
                loads.forEach(CompletableFuture::join);prepareAir();
                String subset=System.getProperty("gv2.nexusEntitySubset","");
                if(!subset.isEmpty()){
                    switch(subset){
                        case "nbt"->NexusMobNbtChecks.run(level,origin.add(0,8,0),checks);
                        case "equipment"->NexusMobEquipmentChecks.run(level,profile,origin.add(0,8,0),checks);
                        case "pools"->NexusSpawnPoolChecks.run(level,profile,origin.add(0,8,0),checks);
                        default->throw new IllegalArgumentException("Unknown native entity fixture subset");
                    }
                    finish(null);return;
                }
                NexusEcologyChecks.run(level,profile,origin.add(0,5,0),checks);
                NexusSpawnPoolChecks.run(level,profile,origin.add(0,8,0),checks);
                NexusObjectChecks.run(level,profile,origin.add(0,8,0),checks);
                checks.add("projectiles: "+NexusProjectileProbeChecks.run(level,origin.add(0,12,0),profile));
                NexusAbilityChecks.run(level,origin.add(0,8,0),checks);
                NexusAbilityExecutionChecks.run(level,origin.add(0,10,0),checks);
                NexusMobTraitsChecks.run(level,origin.add(0,8,0),checks);
                NexusMobNbtChecks.run(level,origin.add(0,8,0),checks);
                NexusMobEquipmentChecks.run(level,profile,origin.add(0,8,0),checks);
                NativeAmplifierChecks.run(level,origin.add(0,8,0),checks);
                NexusPotionProjectionChecks.run(level,checks);
                NexusCaveFeatureChecks.run(level,checks);
                groundAndAir();passengerAndCaps();localCap();globalCap();
                expiring=new ItemEntity(level,origin.x,origin.y+5,origin.z,new ItemStack(Items.COBBLESTONE));
                owned.add(expiring);expiring.setNoGravity(true);
                NexusEcology.mark(level,expiring,Identifier.withDefaultNamespace("item"));
                for(String tag:List.copyOf(expiring.entityTags()))if(tag.startsWith("gv2_nexus_expiry_"))expiring.removeTag(tag);
                expiring.addTag("gv2_nexus_expiry_"+(level.getGameTime()+3));
                require(level.addFreshEntity(expiring),"native expiry fixture insertion");
                phase=1;wait=0;return;
            }
            if(phase==1){
                if(++wait<6)return;
                require(expiring.isRemoved()&&level.getEntity(expiring.getUUID())==null,"persisted managed TTL removes actual loaded item");
                checks.add("ecology TTL: actual marked item with persisted expiry removed after native world ticks");
                beginCrystals();phase=2;return;
            }
            if(phase==2){
                long elapsed=level.getGameTime()-chainTick;
                if(elapsed==1)require(crystals.get(1).isRemoved()&&!crystals.get(2).isRemoved(),"first queued blast advances exactly one link");
                if(elapsed<5)return;
                require(crystals.stream().allMatch(Entity::isRemoved),"queued native crystal blast chain reaches all three crystals");
                checks.add("crystals: explosion damage queues removed crystal; native world ticks propagate three-crystal chain without synchronous recursion");
                finish(null);
            }
        }catch(Throwable failure){
            // A queued native blast must drain before restoring blocks, even when an assertion fails.
            if(!crystals.isEmpty()&&level.getGameTime()-chainTick<8){deferredFailure=failure;phase=3;}
            else finish(failure);
        }
    });}

    private void prepareAir(){
        BlockPos at=BlockPos.containing(origin);
        for(var e:level.getEntities(null,AABB.ofSize(origin.add(0,15,0),48,54,48)))preexisting.add(e.getUUID());
        require(preexisting.isEmpty(),"reserved high-air fixture patch is occupied");
        patchOwned=true;
        for(int y=219;y<=260;y++)for(int z=-23;z<=23;z++)for(int x=-23;x<=23;x++){
            var pos=new BlockPos(at.getX()+x,y,at.getZ()+z);var before=level.getBlockState(pos);
            require(!before.hasBlockEntity(),"fixture air patch contains block entity at "+pos);
            var next=y==219&&Math.abs(x)<=8&&Math.abs(z)<=8?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState();
            if(before!=next){blocks.put(pos,before);level.setBlock(pos,next,2);}
        }
        checks.add("fixture: nine spawn-area chunks explicitly loaded; bounded high air patch and support platform captured for restoration");
    }
    private void groundAndAir(){
        var villager=NexusEntitySpawning.create(level,Identifier.withDefaultNamespace("villager"),origin.add(0,7,0),profile);
        owned.add(villager);require(villager instanceof Mob&&Math.abs(villager.getY()-220)<.001,"native ground mob lowers onto support");
        var arrow=NexusEntitySpawning.create(level,Identifier.withDefaultNamespace("arrow"),origin.add(0,7,0),profile);
        owned.add(arrow);require(arrow!=null&&Math.abs(arrow.getY()-227)<.001,"nonmob projectile retains requested air height");
        var special=NexusEntitySpawning.create(level,NexusSpecialMobs.slotId(1),origin.add(0,5,0),profile);
        owned.add(special);require(special instanceof Mob&&NexusMobAbilities.has((Mob)special),"special factory attaches generated native mob abilities");
        var graph=NexusEntitySpawning.graph(special);require(!graph.isEmpty()&&graph.size()<=8,"special passenger graph bounded");
        for(var e:graph)require(level.getEntity(e.getUUID())==null,"factory never adds generated riders");
        NexusEntitySpawning.discardGraph(special);villager.discard();arrow.discard();
        checks.add("factory placement: ground villagers land, projectiles remain in air, special abilities attach before addition with bounded passenger graph");
    }
    private Mob nativeMob(EntityType<? extends Mob> type,Vec3 at){
        var mob=type.create(level,EntitySpawnReason.TRIGGERED);require(mob!=null,"native mob creation");
        mob.setPos(at);mob.setNoAi(true);owned.add(mob);return mob;
    }
    private void passengerAndCaps(){
        var root=nativeMob(EntityTypes.COW,origin);var rider=nativeMob(EntityTypes.PIG,origin);var top=nativeMob(EntityTypes.SHEEP,origin);
        require(rider.startRiding(root,true,false)&&top.startRiding(rider,true,false),"native passenger attachment");root.positionRider(rider);rider.positionRider(top);
        NexusEcology.markGraph(level,root,Identifier.withDefaultNamespace("cow"));
        var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());
        require(root.save(output),"native passenger root NBT save");
        var loaded=EntityType.loadEntityRecursive(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()),level,EntitySpawnReason.LOAD,EntityProcessor.NOP);
        require(loaded!=null&&NexusEntitySpawning.graph(loaded).size()==3,"native passenger NBT restores all three nodes");
        NexusEntitySpawning.discardGraph(loaded);
        require(NexusEntitySpawning.addManaged(level,root,Identifier.withDefaultNamespace("cow")),"native wholegraph addition");
        for(var e:List.of(root,rider,top))require(level.getEntity(e.getUUID())==e&&e.entityTags().stream().anyMatch(t->t.startsWith("gv2_nexus_entity_")),"loaded child has managed accounting tag");
        var a=nativeMob(EntityTypes.COW,origin.add(3,0,0));var b=nativeMob(EntityTypes.COW,origin.add(-3,0,0));
        require(NexusEntitySpawning.addManaged(level,a,Identifier.withDefaultNamespace("cow"))&&NexusEntitySpawning.addManaged(level,b,Identifier.withDefaultNamespace("cow")),"fill real cow variant cap");
        var denied=nativeMob(EntityTypes.COW,origin);
        require(!NexusEntitySpawning.addManaged(level,denied,Identifier.withDefaultNamespace("cow"))&&denied.isRemoved(),"fourth loaded cow rejected and discarded");
        NexusEntitySpawning.discardGraph(root);a.discard();b.discard();
        var pending=new ArrayList<Mob>();for(int i=0;i<4;i++)pending.add(nativeMob(EntityTypes.COW,origin));
        for(int i=1;i<4;i++)require(pending.get(i).startRiding(pending.get(i-1),true,false),"pending cap graph riding");
        require(!NexusEcology.canSpawnGraph(level,pending.getFirst(),Identifier.withDefaultNamespace("cow")),"pending graph counts four cows before insertion");
        require(!NexusEntitySpawning.prepareManaged(level,pending.getFirst(),Identifier.withDefaultNamespace("cow"))&&pending.stream().allMatch(Entity::isRemoved),"whole denied graph discarded");
        checks.add("passengers: native three-node NBT roundtrip/addition and per-child marks; actual cow cap and pending same-type graph cap enforce full-tree cleanup");
    }
    private void localCap(){
        var local=new ArrayList<Entity>();
        try{
            // Fixture-only imported saved tags exercise accounting independently of variant caps.
            for(int i=0;i<NexusEcologyRules.MAX_LOCAL_MOBS;i++){
                var e=EntityTypes.ARMOR_STAND.create(level,EntitySpawnReason.TRIGGERED);require(e!=null,"local cap marker");
                e.setPos(origin.add(0,4,0));e.setNoGravity(true);owned.add(e);local.add(e);
                NexusEcology.mark(level,e,Identifier.fromNamespaceAndPath("gv2_probe","local_"+i));require(level.addFreshEntity(e),"native local cap marker insertion");
            }
            require(!NexusEcology.canSpawn(level,Identifier.withDefaultNamespace("pig"),origin),"32 real managed neighbors block next spawn");
            checks.add("local cap: 32 actual loaded managed fixture entities reject additional spawn; fixture imports distinct saved IDs to isolate local from variant caps");
        }finally{local.forEach(Entity::discard);}
    }
    private void beginCrystals(){
        chainTick=level.getGameTime();
        for(int i=0;i<3;i++){
            var crystal=EntityTypes.END_CRYSTAL.create(level,EntitySpawnReason.TRIGGERED);require(crystal!=null,"native crystal creation");
            crystal.setPos(origin.add(-12+i*8,24,0));crystal.setShowBottom(false);owned.add(crystal);crystals.add(crystal);
            require(level.addFreshEntity(crystal),"native crystal insertion");
        }
        require(crystals.getFirst().hurtServer(level,level.damageSources().explosion(null,null),1),"initial explosion damage accepted");
        require(crystals.getFirst().isRemoved()&&!crystals.get(1).isRemoved()&&!crystals.get(2).isRemoved(),"explosion-source crystal removal queues rather than recurses");
    }
    private void globalCap(){
        var local=new ArrayList<Entity>();var candidate=Identifier.fromNamespaceAndPath("gv2_probe","global_candidate");
        // A pure cap query in unloaded space isolates world accounting from the local neighborhood.
        // No entity is placed there and no chunk is requested.
        Vec3 remote=origin.add(1024,0,1024);
        try{
            require(NexusEcology.canSpawn(level,candidate,remote),"global fixture has initial budget");
            for(int i=0;i<NexusEcologyRules.MAX_WORLD_MOBS&&NexusEcology.canSpawn(level,candidate,remote);i++){
                var e=EntityTypes.ARMOR_STAND.create(level,EntitySpawnReason.TRIGGERED);require(e!=null,"global cap marker");
                e.setPos(origin.add(0,4,0));e.setNoGravity(true);owned.add(e);local.add(e);
                NexusEcology.mark(level,e,Identifier.fromNamespaceAndPath("gv2_probe","global_"+i));
                require(level.addFreshEntity(e),"native global accounting marker insertion");
            }
            require(!local.isEmpty()&&!NexusEcology.canSpawn(level,candidate,remote),"actual loaded population reaches global cap");
            local.getLast().discard();
            require(NexusEcology.canSpawn(level,candidate,remote),"unloading one managed entity releases global budget");
            checks.add("global cap: actual loaded managed population saturates world budget; remote cap-only query isolates local limits without requesting chunks; removal releases one slot");
        }finally{local.forEach(Entity::discard);}
    }
    private void finish(Throwable failure){
        if(finished)return;finished=true;
        if(failure!=null)failure.printStackTrace();String error=failure==null?"":failure.toString();
        try{
            for(var entity:owned)if(entity!=null)NexusEntitySpawning.discardGraph(entity);
            // All native secondary fixture entities remain in the captured high-air patch.
            if(patchOwned)for(var e:level.getEntities(null,AABB.ofSize(origin.add(0,15,0),48,54,48)))if(!preexisting.contains(e.getUUID())&&!(e instanceof net.minecraft.world.entity.player.Player))e.discard();
            for(var entry:blocks.entrySet())level.setBlock(entry.getKey(),entry.getValue(),2);
        }catch(Throwable cleanup){if(error.isEmpty())error=cleanup.toString();else error+="; cleanup: "+cleanup;}
        finally{if(level!=null)for(var e:forced.entrySet())if(!e.getValue())level.getChunkSource().updateChunkForced(e.getKey(),false);}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error,"restored_blocks",blocks.size(),"forced_chunks",forced.size())));}
        catch(Exception write){throw new RuntimeException(write);}
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
