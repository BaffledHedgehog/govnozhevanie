package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.govnoshevanie2.AdvancedEnchantmentResistance;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep vanilla damage and knockback bases while resisting their enchantment-added deltas. */
@Mixin(EnchantmentHelper.class)
abstract class AdvancedEnchantmentResistanceMixin {
    @ModifyReturnValue(method = {"modifyDamage","modifyFallBasedDamage"}, at = @At("RETURN"))
    private static float gv2$resistEnchantedDamage(float result, ServerLevel level, ItemStack stack, Entity target,
                                                    DamageSource source, float base) {
        return AdvancedEnchantmentResistance.delta(target, base, result);
    }

    @ModifyReturnValue(method = "modifyArmorEffectiveness", at = @At("RETURN"))
    private static float gv2$resistBreach(float result,ServerLevel level,ItemStack stack,Entity target,
                                         DamageSource source,float base){
        return result<base?base+(result-base)*AdvancedEnchantmentResistance.scale(target):result;
    }

    @ModifyReturnValue(method = "modifyKnockback", at = @At("RETURN"))
    private static float gv2$resistEnchantedKnockback(float result, ServerLevel level, ItemStack stack, Entity target,
                                                       DamageSource source, float base) {
        return AdvancedEnchantmentResistance.delta(target, base, result);
    }
}
