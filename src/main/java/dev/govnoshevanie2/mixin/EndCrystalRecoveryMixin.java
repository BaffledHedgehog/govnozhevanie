package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndFightRecovery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EndCrystal.class)
public abstract class EndCrystalRecoveryMixin {
    @Unique private boolean govnoshevanie2$beingDamaged;

    @Inject(method = "hurtServer", at = @At("HEAD"))
    private void govnoshevanie2$beginDamage(ServerLevel level, DamageSource source, float amount,
                                             CallbackInfoReturnable<Boolean> cir) {
        govnoshevanie2$beingDamaged = true;
    }

    @Inject(method = "hurtServer", at = @At("RETURN"))
    private void govnoshevanie2$finishDamage(ServerLevel level, DamageSource source, float amount,
                                              CallbackInfoReturnable<Boolean> cir) {
        govnoshevanie2$beingDamaged = false;
    }

    @Inject(method = "onDestroyedBy", at = @At("HEAD"))
    private void govnoshevanie2$rememberSpikeCrystal(ServerLevel level, DamageSource source, CallbackInfo ci) {
        if (govnoshevanie2$beingDamaged) EndFightRecovery.recordDestroyed(level, (EndCrystal) (Object) this);
    }
}
