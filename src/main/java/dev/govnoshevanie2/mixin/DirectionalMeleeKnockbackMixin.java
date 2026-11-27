package dev.govnoshevanie2.mixin;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sends direct living attackers' melee knockback along their full three-dimensional view vector. */
@Mixin(LivingEntity.class)
public abstract class DirectionalMeleeKnockbackMixin {
    @Inject(method = "knockback(DDDLnet/minecraft/world/damagesource/DamageSource;FZ)V", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$fullViewKnockback(double power, double x, double z, DamageSource source,
                                                  float damage, boolean fromEffect, CallbackInfo ci) {
        if (!(source.getEntity() instanceof LivingEntity attacker) || source.getDirectEntity() != attacker
                || !(source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO) || source.is(DamageTypes.MACE_SMASH)
                || source.is(DamageTypes.STING) || source.is(DamageTypes.SPEAR))) return;
        var victim = (LivingEntity)(Object)this;
        double scale = power * (1.0 - victim.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
        if (!(scale > 0.0)) { ci.cancel(); return; }
        Vec3 look = attacker.getLookAngle();
        Vec3 old = victim.getDeltaMovement();
        victim.setDeltaMovement(old.x * 0.5 + look.x * scale,
                old.y * 0.5 + look.y * scale,
                old.z * 0.5 + look.z * scale);
        victim.needsSync = true;
        ci.cancel();
    }
}
