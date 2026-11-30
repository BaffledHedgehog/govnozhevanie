package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MinecartGrimExemption;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class EntityMinecartMountMixin {
    @Inject(method = "startRiding(Lnet/minecraft/world/entity/Entity;ZZ)Z", at = @At("RETURN"))
    private void govnoshevanie2$refreshMinecartMount(Entity vehicle, boolean force, boolean emitEvent,
                                                      CallbackInfoReturnable<Boolean> cir) {
        MinecartGrimExemption.refresh((Entity) (Object) this);
    }

    @Inject(method = "stopRiding()V", at = @At("RETURN"))
    private void govnoshevanie2$clearMinecartMount(CallbackInfo ci) {
        MinecartGrimExemption.refresh((Entity) (Object) this);
    }
}
