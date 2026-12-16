package dev.govnoshevanie2.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.world.effect.HungerMobEffect")
abstract class NexusHighAmplifierHungerMixin {
    @Inject(method = "applyEffectTick", at = @At("HEAD"), cancellable = true)
    private void gv2$positiveExhaustion(ServerLevel level, LivingEntity entity, int amplifier, CallbackInfoReturnable<Boolean> cir) {
        if (amplifier != Integer.MAX_VALUE) return;
        if (entity instanceof Player player) player.causeFoodExhaustion((float) (.005 * ((double) amplifier + 1)));
        cir.setReturnValue(true);
    }
}
