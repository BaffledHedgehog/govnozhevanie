package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.govnoshevanie2.SteelEquipment;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class SteelArmorProjectileMixin {
    @ModifyReturnValue(method = "getDamageAfterMagicAbsorb", at = @At("RETURN"))
    private float govnoshevanie2$steelProjectileResistance(float damage, DamageSource source, float incomingDamage) {
        return SteelEquipment.projectileDamage((LivingEntity) (Object) this, source, damage);
    }
}
