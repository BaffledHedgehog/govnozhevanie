package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.InclusiveRange;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.Optional;

@Mixin(BaseSpawner.class)
public abstract class NexusSpawnerMixin implements NexusSpawnerAccess {
    @Unique private Entity gv2$pendingGraph;
    @Unique private boolean gv2$vanillaSilverfish;
    @Unique private boolean gv2$minecart;
    @Shadow private SpawnData nextSpawnData;
    @Shadow private WeightedList<SpawnData> spawnPotentials;
    @Shadow private Entity displayEntity;
    @Shadow private int spawnCount;
    @Shadow private int spawnDelay;
    @Shadow protected abstract boolean isNearPlayer(Level level,BlockPos pos);
    @Shadow protected abstract void delay(Level level,BlockPos pos);
    @Shadow protected abstract void setNextSpawnData(Level level,BlockPos pos,SpawnData data);
    @Override public void gv2$configure(ServerLevel level,BlockPos pos,Identifier type,long seed){
        if(gv2$vanillaSilverfish||!NexusProfile.isNexus(level.dimension()))return;
        var nativeType=NexusEntitySpawning.type(level,type);if(nativeType==null)return;
        var entity=new CompoundTag();entity.putString("id",BuiltInRegistries.ENTITY_TYPE.getKey(nativeType).toString());
        if(nativeType==EntityTypes.SPAWNER_MINECART)entity.merge(NexusEntitySpawning.spawnerMinecartData(level,pos,seed));
        entity.putString(NexusEntitySpawning.SPAWNER_TYPE,type.toString());entity.putLong(NexusEntitySpawning.SPAWNER_SEED,seed);
        var light=new InclusiveRange<Integer>(0,15);
        var data=new SpawnData(entity,Optional.of(new SpawnData.CustomSpawnRules(light,light)),Optional.empty());
        spawnPotentials=WeightedList.of(data);setNextSpawnData(level,pos,data);displayEntity=null;spawnCount=2;
    }
    @Override public boolean gv2$isVanillaSilverfish(){return gv2$vanillaSilverfish;}
    @Override public void gv2$setMinecart(){gv2$minecart=true;}
    @Override public boolean gv2$isMinecart(){return gv2$minecart;}
    @Override public void gv2$preserveSilverfish(Level level,BlockPos pos){
        if(gv2$vanillaSilverfish)return;
        gv2$vanillaSilverfish=true;
        var entity=new CompoundTag();entity.putString("id","minecraft:silverfish");
        var data=new SpawnData(entity,Optional.empty(),Optional.empty());
        // FEATURES may run on a generation worker. SpawnerBlockEntity's virtual
        // setter notifies ServerLevel and synchronously requests the unfinished
        // chunk. Store native fields directly; loaded-world repair notifies separately.
        spawnPotentials=WeightedList.of(data);nextSpawnData=data;displayEntity=null;
        // Restore the native population size if an earlier patch randomized this room.
        spawnCount=4;
    }
    @Inject(method="load",at=@At("TAIL"))
    private void gv2$loadVanilla(Level level,BlockPos pos,ValueInput input,CallbackInfo ci){
        gv2$vanillaSilverfish=false;
        if(input.getBooleanOr("gv2_nexus_stronghold_silverfish",false))gv2$preserveSilverfish(level,pos);
    }
    @Inject(method="save",at=@At("TAIL"))
    private void gv2$saveVanilla(net.minecraft.world.level.storage.ValueOutput output,CallbackInfo ci){
        output.putBoolean("gv2_nexus_stronghold_silverfish",gv2$vanillaSilverfish);
    }
    @Unique private boolean gv2$configured(){return !gv2$vanillaSilverfish&&nextSpawnData!=null&&nextSpawnData.getEntityToSpawn().contains(NexusEntitySpawning.SPAWNER_TYPE);}
    @Unique private boolean gv2$configured(Level level){return NexusProfile.isNexus(level.dimension())&&gv2$configured();}
    @Inject(method="serverTick",at=@At("HEAD"),cancellable=true)
    private void gv2$nexusPool(ServerLevel level,BlockPos pos,CallbackInfo ci){
        if(!NexusProfile.isNexus(level.dimension()))return;
        var profile=NexusWorlds.profile(level);
        if(profile!=null&&!gv2$minecart&&!gv2$vanillaSilverfish)NexusEntitySpawning.protectStrongholdSpawner(level,pos,profile,(NexusSpawnerAccess)this);
        if(gv2$vanillaSilverfish)return;
        if(profile!=null&&gv2$configured()){
            var data=nextSpawnData.getEntityToSpawn();
            if(data.getStringOr(NexusEntitySpawning.SPAWNER_TYPE,"").equals("minecraft:spawner_minecart")&&!data.contains("SpawnData"))
                gv2$configure(level,pos,Identifier.withDefaultNamespace("spawner_minecart"),data.getLongOr(NexusEntitySpawning.SPAWNER_SEED,profile.seed()));
        }
        if(profile!=null&&!NexusEntitySpawning.spawnerEntryAllowed(level,(BaseSpawner)(Object)this,profile,pos,gv2$currentEntry())){
            // A cart crossing a biome boundary must choose from its new biome's subset.
            // If that subset contains only spawner carts, an unconfigured cart must stay idle
            // instead of falling through to the native default pig factory.
            if(!NexusEntitySpawning.configureSpawner(level,(BaseSpawner)(Object)this,profile,Vec3.atCenterOf(pos))){
                gv2$discardPending(level);ci.cancel();return;
            }
            var block=level.getBlockEntity(pos);if(block!=null)block.setChanged();
        }
        if(gv2$configured(level)&&spawnDelay==0&&isNearPlayer(level,pos)){
            var id=Identifier.tryParse(nextSpawnData.getEntityToSpawn().getStringOr(NexusEntitySpawning.SPAWNER_TYPE,""));
            if(id!=null&&!NexusBossSpawns.allow(level,id,level.getRandom())){
                // Consume an ordinary native cycle. Returning a failed factory/add
                // would leave delay at zero and retry every tick, defeating rarity.
                gv2$discardPending(level);delay(level,pos);ci.cancel();
            }
        }
    }
    @Unique private NexusSpawnPoolRules.Entry gv2$currentEntry(){
        if(!gv2$configured())return null;
        var data=nextSpawnData.getEntityToSpawn();
        var id=Identifier.tryParse(data.getStringOr(NexusEntitySpawning.SPAWNER_TYPE,""));
        return id==null?null:new NexusSpawnPoolRules.Entry(id.toString(),data.getLongOr(NexusEntitySpawning.SPAWNER_SEED,0));
    }
    @WrapOperation(method="serverTick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/EntityType;loadEntityRecursive(Lnet/minecraft/world/level/storage/ValueInput;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/EntityProcessor;)Lnet/minecraft/world/entity/Entity;"))
    private Entity gv2$create(ValueInput input,Level level,EntitySpawnReason reason,EntityProcessor processor,Operation<Entity> original,@Local Vec3 at){
        if(!gv2$configured(level)||!(level instanceof ServerLevel server))return original.call(input,level,reason,processor);
        gv2$discardPending(server);
        var data=nextSpawnData.getEntityToSpawn();var id=Identifier.tryParse(data.getStringOr(NexusEntitySpawning.SPAWNER_TYPE,""));
        if(id==null||!NexusEcology.canSpawn(server,id,at))return null;
        long seed=data.getLongOr(NexusEntitySpawning.SPAWNER_SEED,server.getSeed());
        var entry=new dev.govnoshevanie2.NexusSpawnPoolRules.Entry(id.toString(),seed);
        var profile=NexusEntitySpawning.profile(server,seed);
        if(!dev.govnoshevanie2.NexusSpawnPools.contains(server,profile,BlockPos.containing(at),entry))return null;
        var entity=NexusEntitySpawning.create(server,entry,at,profile);
        if(entity==null)return null;
        if(!dev.govnoshevanie2.NexusSpawnPools.contains(server,profile,entity.blockPosition(),entry)){
            NexusEntitySpawning.discardGraph(entity);return null;
        }
        if(!NexusEntitySpawning.prepareManaged(server,entity,id))return null;
        gv2$pendingGraph=entity;return entity;
    }
    @Unique private void gv2$discardPending(ServerLevel level){
        if(gv2$pendingGraph!=null&&level.getEntity(gv2$pendingGraph.getUUID())!=gv2$pendingGraph)NexusEntitySpawning.discardGraph(gv2$pendingGraph);
        gv2$pendingGraph=null;
    }
    @Inject(method="serverTick",at=@At("RETURN"))
    private void gv2$discardSkippedGraphs(ServerLevel level,BlockPos pos,CallbackInfo ci){gv2$discardPending(level);}
    @WrapOperation(method="serverTick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Mob;checkSpawnObstruction(Lnet/minecraft/world/level/LevelReader;)Z"))
    private boolean gv2$environment(Mob mob,LevelReader level,Operation<Boolean> original){return level instanceof Level world&&gv2$configured(world)||original.call(mob,level);}
    @WrapOperation(method="serverTick",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;tryAddFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean gv2$addGraph(ServerLevel level,Entity entity,Operation<Boolean> original){
        if(!gv2$configured(level))return original.call(level,entity);
        gv2$pendingGraph=null;
        var data=nextSpawnData.getEntityToSpawn();var id=Identifier.tryParse(data.getStringOr(NexusEntitySpawning.SPAWNER_TYPE,""));
        if(id==null){NexusEntitySpawning.discardGraph(entity);return false;}
        // Recheck the whole pending graph at the actual native add point.
        if(!NexusEntitySpawning.prepareManaged(level,entity,id))return false;
        if(original.call(level,entity)){NexusEntitySpawning.commitGraph(entity);return true;}
        NexusEntitySpawning.discardGraph(entity);return false;
    }
}
