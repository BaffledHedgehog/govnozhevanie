package dev.govnoshevanie2.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Use vanilla's impulse tolerance for server-issued knockback beyond ordinary movement speeds. */
@Mixin(LivingEntity.class)
abstract class StrongKnockbackGraceMixin {
    @Inject(method = "knockback(DDDLnet/minecraft/world/damagesource/DamageSource;FZ)V", at = @At("RETURN"))
    private void gv2$allowStrongKnockback(double strength, double x, double z, DamageSource source,
                                         float damage, boolean fromAttack, CallbackInfo ci) {
        if (strength <= 0 || !((Object) this instanceof ServerPlayer player)) return;
        double speed = player.getDeltaMovement().horizontalDistance();
        if (!Double.isFinite(speed) || speed <= 4) return;
        // Air drag is 0.91 per tick; cover the fast part of the impulse plus one second for delivery.
        int ticks = 20 + (int) Math.ceil(Math.log(speed / 4) / -Math.log(.91));
        player.applyPostImpulseGraceTime(Math.min(ticks, 240));
    }
}
