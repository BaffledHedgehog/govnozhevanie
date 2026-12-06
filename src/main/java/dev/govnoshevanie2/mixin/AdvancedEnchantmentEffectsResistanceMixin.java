package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.AdvancedEnchantmentResistance;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.effects.DamageEntity;
import net.minecraft.world.item.enchantment.effects.Ignite;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Enchantment entity effects and flame arrows contribute only their reduced added values. */
@Mixin(Ignite.class)
abstract class AdvancedEnchantmentIgniteResistanceMixin {
    @WrapOperation(method = "apply", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/Entity;igniteForSeconds(F)V"))
    private void gv2$resistFireAspect(Entity target, float seconds, Operation<Void> original,
                                      ServerLevel level, int enchantmentLevel, EnchantedItemInUse item,
                                      Entity victim, Vec3 position) {
        original.call(target, AdvancedEnchantmentResistance.scaleEnchantmentOnly(victim, seconds));
    }
}

@Mixin(AbstractArrow.class)
abstract class AdvancedEnchantmentFlameArrowResistanceMixin {
    @WrapOperation(method = "onHitEntity", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/Entity;igniteForSeconds(F)V"))
    private void gv2$resistFlameArrow(Entity target, float seconds, Operation<Void> original, EntityHitResult hit) {
        var arrow = (AbstractArrow) (Object) this;
        if (arrow.level() instanceof ServerLevel level)
            seconds = AdvancedEnchantmentResistance.flameArrowFire(hit.getEntity(), level, arrow.getWeaponItem(), seconds);
        original.call(target, seconds);
    }
}

@Mixin(DamageEntity.class)
abstract class AdvancedEnchantmentDamageEntityResistanceMixin {
    @WrapOperation(method = "apply", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/Entity;hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean gv2$resistDirectEnchantmentDamage(Entity target, ServerLevel level,
            net.minecraft.world.damagesource.DamageSource source, float damage, Operation<Boolean> original,
            ServerLevel applyLevel, int enchantmentLevel, EnchantedItemInUse item, Entity victim, Vec3 position) {
        return original.call(target, level, source, AdvancedEnchantmentResistance.scaleEnchantmentOnly(victim, damage));
    }
}
