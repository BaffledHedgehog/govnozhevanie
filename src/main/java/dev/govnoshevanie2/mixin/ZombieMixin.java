package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Content;
import dev.govnoshevanie2.PhaseleonZombie;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Replace the native event; never layer a second sound over vanilla zombie audio. */
@Mixin(Zombie.class)
public abstract class ZombieMixin {
    @Inject(method = "getAmbientSound", at = @At("HEAD"), cancellable = true)
    private void phaseleonAmbient(CallbackInfoReturnable<SoundEvent> result) {
        if (PhaseleonZombie.isPhase((Entity)(Object)this)) result.setReturnValue(Content.PHASE_AMBIENT);
    }

    @Inject(method = "getHurtSound", at = @At("HEAD"), cancellable = true)
    private void phaseleonHurt(DamageSource source, CallbackInfoReturnable<SoundEvent> result) {
        if (PhaseleonZombie.isPhase((Entity)(Object)this)) result.setReturnValue(Content.PHASE_HURT);
    }

    @Inject(method = "getDeathSound", at = @At("HEAD"), cancellable = true)
    private void phaseleonDeath(CallbackInfoReturnable<SoundEvent> result) {
        if (PhaseleonZombie.isPhase((Entity)(Object)this)) result.setReturnValue(Content.PHASE_DEATH);
    }

    @Inject(method = "getStepSound", at = @At("HEAD"), cancellable = true)
    private void phaseleonStep(CallbackInfoReturnable<SoundEvent> result) {
        if (PhaseleonZombie.isPhase((Entity)(Object)this)) result.setReturnValue(Content.PHASE_STEP);
    }

    @Inject(method = "convertsInWater", at = @At("HEAD"), cancellable = true)
    private void phaseleonKeepsVariant(CallbackInfoReturnable<Boolean> result) {
        if (PhaseleonZombie.isPhase((Entity)(Object)this)) result.setReturnValue(false);
    }
}
