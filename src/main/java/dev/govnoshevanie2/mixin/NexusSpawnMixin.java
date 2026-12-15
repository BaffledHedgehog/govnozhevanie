package dev.govnoshevanie2.mixin;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.govnoshevanie2.NexusProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
/** Keep native collision/fluid placement and light checks; allow the generated solid surface palette. */
@Mixin(SpawnPlacements.class)
public abstract class NexusSpawnMixin {
    @ModifyReturnValue(method="checkSpawnRules",at=@At("RETURN"))
    private static <T extends Entity> boolean nexus$surface(boolean original,EntityType<T> type,ServerLevelAccessor level,EntitySpawnReason reason,BlockPos pos,RandomSource random){
        if(original||reason!=EntitySpawnReason.NATURAL||!NexusProfile.isNexus(level.getLevel().dimension()))return original;
        if(!SpawnPlacements.isSpawnPositionOk(type,level,pos))return false;
        if(type.getCategory()==MobCategory.MONSTER)return level.getRawBrightness(pos,0)<=random.nextInt(8);
        if(type.getCategory()==MobCategory.CREATURE)return level.getRawBrightness(pos,0)>=4;
        return false;
    }
}
