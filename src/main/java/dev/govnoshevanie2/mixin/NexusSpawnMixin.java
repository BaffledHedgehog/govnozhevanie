package dev.govnoshevanie2.mixin;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.govnoshevanie2.NexusProfile;
import dev.govnoshevanie2.NexusBossSpawns;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
/** Nexus selects its ecology; native position/collision checks still run separately. */
@Mixin(SpawnPlacements.class)
public abstract class NexusSpawnMixin {
    @ModifyReturnValue(method="checkSpawnRules",at=@At("RETURN"))
    private static <T extends Entity> boolean nexus$surface(boolean original,EntityType<T> type,ServerLevelAccessor level,EntitySpawnReason reason,BlockPos pos,RandomSource random){
        if(reason==EntitySpawnReason.NATURAL&&NexusProfile.isNexus(level.getLevel().dimension()))
            return dev.govnoshevanie2.NexusSpawnPools.allowsNative(level.getLevel(),pos,type) && NexusBossSpawns.allow(true,type,random);
        return original;
    }
}
