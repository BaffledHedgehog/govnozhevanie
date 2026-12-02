package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MobEquipmentScaling;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Runs after the project's tracking hook has chosen any custom vanilla-entity variants. */
@Mixin(targets = "net.minecraft.server.level.ServerLevel$EntityCallbacks")
abstract class MobEquipmentScalingTrackingMixin {
    @Inject(method = "onTrackingStart(Lnet/minecraft/world/entity/Entity;)V", at = @At("TAIL"))
    private void gv2$scaleVanillaMobEquipment(Entity entity, CallbackInfo ci) {
        MobEquipmentScaling.initializeAtTracking(entity);
    }
}
