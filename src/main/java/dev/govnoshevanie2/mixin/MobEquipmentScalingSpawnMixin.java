package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MobEquipmentScaling;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Captures the initial location, while equipment waits until variant selection is complete. */
@Mixin(Mob.class)
abstract class MobEquipmentScalingSpawnMixin {
    @Inject(method = "finalizeSpawn", at = @At("TAIL"))
    private void gv2$captureInitialSpawnDistance(CallbackInfoReturnable<?> cir) {
        MobEquipmentScaling.captureSpawnDistance((Mob)(Object)this);
    }
}
