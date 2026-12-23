package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

public final class WorldDecayEnvironmentMixin {
    @Mixin(net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball.class)
    public interface MeteorPower {
        @org.spongepowered.asm.mixin.gen.Accessor("explosionPower") void gv2$power(int value);
    }
    @Mixin(net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball.class)
    public static abstract class MeteorPersistence {
        @Shadow private int explosionPower;
        @Inject(method="addAdditionalSaveData",at=@At("TAIL"))
        private void gv2$savePower(net.minecraft.world.level.storage.ValueOutput output,CallbackInfo ci){output.putInt("ExplosionPower",explosionPower);}
        @Inject(method="readAdditionalSaveData",at=@At("TAIL"))
        private void gv2$loadPower(net.minecraft.world.level.storage.ValueInput input,CallbackInfo ci){
            explosionPower=input.getIntOr("ExplosionPower",explosionPower);
            var fireball=(net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball)(Object)this;
            if(explosionPower==250&&fireball.getOwner()==null&&WorldDecay.applies(fireball.level()))MeteorExplosions.markLegacy(fireball);
        }
        @Inject(method="onHit",at=@At("HEAD"),cancellable=true)
        private void gv2$meteorImpact(net.minecraft.world.phys.HitResult hit,CallbackInfo ci){
            if(MeteorExplosions.impact((net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball)(Object)this,hit.getLocation()))ci.cancel();
        }
    }
    @Mixin(net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile.class)
    public static abstract class MeteorFlight {
        @WrapMethod(method="applyInertia")
        private void gv2$fallingInertia(Operation<Void> original){
            if(!((Object)this instanceof net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball meteor)
                    ||!MeteorExplosions.marked(meteor))original.call();
        }
        @Inject(method="tick",at=@At("HEAD"),cancellable=true)
        private void gv2$waitingImpact(CallbackInfo ci){
            if((Object)this instanceof net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball meteor)
                MeteorExplosions.prepareFlight(meteor);
            if((Object)this instanceof net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball fireball
                    && MeteorExplosions.retryImpact(fireball))ci.cancel();
        }
        @Inject(method="tick",at=@At("RETURN"))
        private void gv2$fallingDrag(CallbackInfo ci){
            if((Object)this instanceof net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball meteor)
                MeteorExplosions.finishFlight(meteor);
        }
    }
    @Mixin(ServerLevel.class)
    public static abstract class Lightning {
        @ModifyArg(method="tickThunder",at=@At(value="INVOKE",target="Lnet/minecraft/util/RandomSource;nextInt(I)I"),index=0)
        private int gv2$frequency(int bound,@Local(argsOnly=true) LevelChunk chunk){
            var level=(ServerLevel)(Object)this;
            return bound==100_000 && WorldDecay.applies(level)?WorldDecayRules.lightningBound(WorldDecay.distance(level,chunk.getPos().getMiddleBlockX(),chunk.getPos().getMiddleBlockZ())):bound;
        }
    }
    @Mixin(FluidState.class)
    public static abstract class DeferredFluids {
        @Inject(method="tick",at=@At("HEAD"),cancellable=true)
        private void gv2$waitForConversion(ServerLevel level,BlockPos pos,BlockState state,CallbackInfo ci){
            if(MeteorExplosions.fluidPending(level,pos)){
                level.scheduleTick(pos,((FluidState)(Object)this).getType(),5);ci.cancel();
            }
        }
    }
    @Mixin(WorldGenRegion.class)
    public static abstract class Features implements WorldDecay.RegionContext {
        @Unique private WorldDecay.Context gv2$context;
        public WorldDecay.Context gv2$context(){return gv2$context;}
        @Inject(method="<init>",at=@At("TAIL"))
        private void gv2$capture(CallbackInfo ci){gv2$context=WorldDecay.context((WorldGenRegion)(Object)this);}
        @ModifyVariable(method="setBlock",at=@At("HEAD"),argsOnly=true)
        private BlockState gv2$water(BlockState state,@Local(argsOnly=true) BlockPos pos){
            return WorldDecay.replaceWater(WorldDecay.context((WorldGenRegion)(Object)this),pos,state);
        }
        @ModifyVariable(method="addFreshEntity",at=@At("HEAD"),argsOnly=true)
        private Entity gv2$village(Entity entity){return RottenVillagers.replace((WorldGenRegion)(Object)this,entity);}
    }
    @Mixin(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.class)
    public static abstract class TemplateEntities {
        @ModifyArg(method="lambda$placeEntities$0",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/ServerLevelAccessor;addFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)V"),index=0)
        private static Entity gv2$village(Entity entity,@Local(argsOnly=true) ServerLevelAccessor level){return RottenVillagers.replace(level,entity);}
    }
    @Mixin({OreFeature.class,ScatteredOreFeature.class})
    public static abstract class Vein {
        @WrapMethod(method="place")
        private boolean gv2$tnt(WorldGenLevel level,ChunkGenerator generator,RandomSource random,BlockPos origin,Operation<Boolean> original){
            boolean tnt=WorldDecayGeneration.tnt(level,origin,random);
            return ScopedValue.where(WorldDecayGeneration.TNT_VEIN,tnt).call(()->original.call(level,generator,random,origin));
        }
    }
    @Mixin(OreFeature.class)
    public static abstract class Ore {
        @ModifyExpressionValue(method="doPlace",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/levelgen/feature/BlockReplacement;state()Lnet/minecraft/world/level/block/state/BlockState;"))
        private BlockState gv2$ore(BlockState state){return WorldDecayGeneration.isTnt() && OreOrigins.isOre(state)?Blocks.TNT.defaultBlockState():state;}
    }
    @Mixin(ScatteredOreFeature.class)
    public static abstract class Scattered {
        @ModifyExpressionValue(method="place",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/levelgen/feature/BlockReplacement;state()Lnet/minecraft/world/level/block/state/BlockState;"))
        private BlockState gv2$ore(BlockState state){return WorldDecayGeneration.isTnt() && OreOrigins.isOre(state)?Blocks.TNT.defaultBlockState():state;}
    }
}
