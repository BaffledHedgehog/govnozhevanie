package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Inverman;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EntityReference;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Invermen never teleport themselves; their attacks reposition players instead. */
@Mixin(Enderman.class)
abstract class EndermanInvermanMixin {
    @Inject(method = "aiStep", at = @At("TAIL"))
    private void gv2$combat(CallbackInfo ci) {
        Inverman.tick((Enderman) (Object) this);
    }

    @Inject(method = {"teleport()Z", "teleport(DDD)Z"}, at = @At("HEAD"), cancellable = true)
    private void gv2$preventSelfTeleport(CallbackInfoReturnable<Boolean> cir) {
        if (Inverman.isInverman((Enderman) (Object) this)) cir.setReturnValue(false);
    }

    @ModifyVariable(method = "setTarget", at = @At("HEAD"), argsOnly = true)
    private LivingEntity gv2$retainTarget(LivingEntity requested) {
        return Inverman.filterTarget((Enderman) (Object) this, requested);
    }

    @ModifyVariable(method = "setPersistentAngerTarget", at = @At("HEAD"), argsOnly = true)
    private EntityReference<LivingEntity> gv2$retainAnger(EntityReference<LivingEntity> requested) {
        return Inverman.retainAnger((Enderman) (Object) this, requested);
    }
}
