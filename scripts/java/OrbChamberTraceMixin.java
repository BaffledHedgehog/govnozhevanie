package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.ObsceneBallItem;
import dev.govnoshevanie2.OrbChamberProbe;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ObsceneBallItem.class, remap = false)
abstract class OrbChamberTraceMixin {
    @Inject(method = "handleImpact(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V", at = @At("HEAD"))
    private static void gv2$impact(ItemEntity ball, Vec3 incoming, Vec3 blocked, Vec3 previous, CallbackInfo ci) {
        OrbChamberProbe.impact(ball,incoming,blocked,previous);
    }

    @Mixin(net.minecraft.server.level.ServerLevel.class)
    static abstract class Spawn {
        @Inject(method = "addFreshEntity", at = @At("HEAD"))
        private void gv2$spawn(net.minecraft.world.entity.Entity entity,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> ci) {
            OrbChamberProbe.spawned(entity);
        }
    }
}
