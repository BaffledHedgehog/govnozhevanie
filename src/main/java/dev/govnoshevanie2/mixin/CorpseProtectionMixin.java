package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PlayerCorpses;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class CorpseProtectionMixin {
    @Inject(method = "checkBelowWorld", at = @At("HEAD"), cancellable = true)
    private void gv2RescueCorpse(CallbackInfo callback) {
        Entity entity = (Entity) (Object) this;
        if (PlayerCorpses.isCorpse(entity)) { PlayerCorpses.rescue(entity); callback.cancel(); }
    }
    @Inject(method = "kill", at = @At("HEAD"), cancellable = true)
    private void gv2ProtectCorpse(ServerLevel level, CallbackInfo callback) {
        if (PlayerCorpses.isCorpse((Entity) (Object) this)) callback.cancel();
    }
}

@Mixin(LivingEntity.class)
abstract class CorpseDamageProtectionMixin {
    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void gv2RefuseDamage(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> callback) {
        if (PlayerCorpses.isCorpse((Entity) (Object) this)) callback.setReturnValue(false);
    }
    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void gv2RefuseDeath(DamageSource source, CallbackInfo callback) {
        if (PlayerCorpses.isCorpse((Entity) (Object) this)) callback.cancel();
    }
    @Inject(method = "kill", at = @At("HEAD"), cancellable = true)
    private void gv2RefuseKill(ServerLevel level, CallbackInfo callback) {
        if (PlayerCorpses.isCorpse((Entity) (Object) this)) callback.cancel();
    }
}
