package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Darkst;
import dev.govnoshevanie2.HellTower;
import dev.govnoshevanie2.RoofMobSight;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class RoofMobSightMixin {
    @Inject(method = "hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
    private void gv2$extendedRoofMobSight(Entity target, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity source = (LivingEntity)(Object)this;
        if (HellTower.isTower(source) || Darkst.isDarkst(source))
            cir.setReturnValue(RoofMobSight.canSee(source, target));
    }
}
