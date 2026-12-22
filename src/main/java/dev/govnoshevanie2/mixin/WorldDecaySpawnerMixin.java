package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.govnoshevanie2.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.InclusiveRange;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.storage.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Optional;

public final class WorldDecaySpawnerMixin {
    @Mixin(BaseSpawner.class)
    public static abstract class Spawner {
        @Unique private boolean gv2$checked,gv2$unrestricted;
        @Shadow private WeightedList<SpawnData> spawnPotentials;
        @Shadow private Entity displayEntity;
        @Shadow private SpawnData nextSpawnData;
        @Shadow protected abstract void setNextSpawnData(Level level,BlockPos pos,SpawnData data);

        @Inject(method="serverTick",at=@At("HEAD"))
        private void gv2$initialize(ServerLevel level,BlockPos pos,CallbackInfo ci){
            if(((NexusSpawnerAccess)this).gv2$isVanillaSilverfish() || !WorldDecay.applies(level) || !level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.SPAWNER))return;
            // Chunk NBT can load on a C2ME worker. Repair and notify only here,
            // on the server thread, before the native spawning code runs.
            if(gv2$unrestricted&&nextSpawnData!=null&&nextSpawnData.getEntityToSpawn().contains(NexusEntitySpawning.SPAWNER_TYPE)){
                gv2$ordinaryMob(level,pos,WorldDecayRules.mix(level.getSeed()^pos.asLong()));
                gv2$notify(level,pos);
            }
            if(gv2$checked)return;
            gv2$checked=true;
            double chance=WorldDecayRules.spawnerProbability(WorldDecay.distance(level,pos.getX(),pos.getZ()));
            long hash=WorldDecayRules.mix(level.getSeed() ^ pos.asLong());
            if((hash>>>11)*0x1.0p-53>=chance)return;
            gv2$ordinaryMob(level,pos,hash);
            gv2$unrestricted=true;
            gv2$notify(level,pos);
        }
        @WrapOperation(method="serverTick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Mob;checkSpawnObstruction(Lnet/minecraft/world/level/LevelReader;)Z"))
        private boolean gv2$environment(Mob mob,LevelReader level,Operation<Boolean> original){return !((NexusSpawnerAccess)this).gv2$isVanillaSilverfish()&&gv2$unrestricted || original.call(mob,level);}
        @Inject(method="load",at=@At("TAIL"))
        private void gv2$load(Level level,BlockPos pos,ValueInput input,CallbackInfo ci){
            gv2$checked=input.getBooleanOr("gv2_decay_checked",false);gv2$unrestricted=input.getBooleanOr("gv2_decay_unrestricted",false);
        }
        @Unique private void gv2$notify(ServerLevel level,BlockPos pos){
            var block=level.getBlockEntity(pos);if(block!=null)block.setChanged();
            var state=level.getBlockState(pos);level.sendBlockUpdated(pos,state,state,2);
        }
        @Unique private void gv2$ordinaryMob(ServerLevel level,BlockPos pos,long seed){
            var types=WorldDecaySpawners.mobTypes(level);
            var selected=types.get((int)Long.remainderUnsigned(WorldDecayRules.mix(seed),types.size()));
            var entity=new CompoundTag();entity.putString("id",BuiltInRegistries.ENTITY_TYPE.getKey(selected).toString());
            var light=new InclusiveRange<Integer>(0,15);
            var data=new SpawnData(entity,Optional.of(new SpawnData.CustomSpawnRules(light,light)),Optional.empty());
            spawnPotentials=WeightedList.of(data);setNextSpawnData(level,pos,data);displayEntity=null;
        }
        @Inject(method="save",at=@At("TAIL"))
        private void gv2$save(ValueOutput output,CallbackInfo ci){output.putBoolean("gv2_decay_checked",gv2$checked);output.putBoolean("gv2_decay_unrestricted",gv2$unrestricted);}
    }
    @Mixin(Entity.class)
    public static abstract class Fire {
        @Inject(method="fireImmune",at=@At("HEAD"),cancellable=true)
        private void gv2$immune(CallbackInfoReturnable<Boolean> ci){if(RottenVillagers.isRotten((Entity)(Object)this))ci.setReturnValue(true);}
        @Inject(method="displayFireAnimation",at=@At("HEAD"),cancellable=true)
        private void gv2$visual(CallbackInfoReturnable<Boolean> ci){if(RottenVillagers.isRotten((Entity)(Object)this))ci.setReturnValue(false);}
    }
    @Mixin(net.minecraft.world.entity.monster.zombie.Zombie.class)
    public static abstract class Sun {
        @Inject(method="isSunSensitive",at=@At("HEAD"),cancellable=true)
        private void gv2$sun(CallbackInfoReturnable<Boolean> ci){if(RottenVillagers.isRotten((Entity)(Object)this))ci.setReturnValue(false);}
    }
}
