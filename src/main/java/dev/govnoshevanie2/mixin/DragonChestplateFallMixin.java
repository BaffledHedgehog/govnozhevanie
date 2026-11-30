package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.DragonChestplate;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class DragonChestplateFallMixin {
    @Inject(method = "causeFallDamage", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$dragonChestplateFallImmunity(double fallDistance, float damageMultiplier,
                                                              DamageSource source,
                                                              CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player player && DragonChestplate.immuneToFall(player)) {
            cir.setReturnValue(false);
        }
    }
}
