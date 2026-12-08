package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MiningDrops;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Captures only synchronous drops created by the drilling suspension's scoped break calls. */
@Mixin(ServerLevel.class)
abstract class DrillingSuspensionCaptureMixin {
    @Inject(method = "addFreshEntity", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$captureItemDrop(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (entity instanceof ItemEntity item && MiningDrops.captureItemDrop(item)) cir.setReturnValue(false);
        else if (entity instanceof ExperienceOrb orb && MiningDrops.captureExperienceDrop(orb)) cir.setReturnValue(false);
    }

}

@Mixin(ExperienceOrb.class)
abstract class DrillingSuspensionExperienceMixin {
    @ModifyVariable(method = "award", at = @At("HEAD"), argsOnly = true, index = 1)
    private static Vec3 govnoshevanie2$captureExperienceOrigin(Vec3 origin, ServerLevel level, Vec3 position, int amount) {
        return MiningDrops.captureExperienceOrigin(level, origin);
    }
}
