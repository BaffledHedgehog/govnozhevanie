package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusMobLanding;
import dev.govnoshevanie2.NexusEntitySpawning;
import dev.govnoshevanie2.NexusProfile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.stream.Stream;

public final class NexusMobLandingMixin {
    @Mixin(Mob.class)
    public static abstract class Finalize {
        @Inject(method="finalizeSpawn",at=@At("RETURN"))
        private void gv2$ground(ServerLevelAccessor accessor,DifficultyInstance difficulty,EntitySpawnReason reason,SpawnGroupData group,CallbackInfoReturnable<SpawnGroupData> ci){
            if(!(accessor instanceof ServerLevel level)||!NexusProfile.isNexus(level.dimension()))return;
            if(!NexusMobLanding.accepts(reason))return;
            var mob=(Mob)(Object)this;
            if(!NexusMobLanding.settle(level,mob))NexusEntitySpawning.discardGraph(mob);
        }
    }
    @Mixin(ServerLevel.class)
    public static abstract class WorldGeneration {
        // WorldGenRegion mobs cannot read live chunks during generation. Finish
        // their placement when the newly generated entity stream enters the live level.
        @ModifyVariable(method="addWorldGenChunkEntities",at=@At("HEAD"),argsOnly=true)
        private Stream<Entity> gv2$groundGenerated(Stream<Entity> entities){
            var level=(ServerLevel)(Object)this;
            if(!NexusProfile.isNexus(level.dimension()))return entities;
            return entities.filter(entity->NexusMobLanding.generated(level,entity));
        }
    }
}
