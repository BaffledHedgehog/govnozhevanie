package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.AdvancedArmor;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(LivingEntity.class)
abstract class AdvancedGliderDurabilityMixin {
    @WrapOperation(method = "updateFallFlying", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/ItemStack;hurtAndBreak(ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V"))
    private void gv2$gliderWear(ItemStack stack, int amount, LivingEntity wearer, EquipmentSlot slot,
                               Operation<Void> original) {
        AdvancedArmor.gliderWear(stack, slot, () -> original.call(stack, amount, wearer, slot));
    }
}

@Mixin(EnchantmentHelper.class)
abstract class AdvancedGliderUnbreakingMixin {
    @ModifyArg(method = "lambda$processDurabilityChange$0", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/enchantment/Enchantment;modifyDurabilityChange(Lnet/minecraft/server/level/ServerLevel;ILnet/minecraft/world/item/ItemStack;Lorg/apache/commons/lang3/mutable/MutableFloat;)V"), index = 2)
    private static ItemStack gv2$gliderUnbreaking(ItemStack stack, @Local(argsOnly = true) Holder<Enchantment> enchantment) {
        return enchantment.is(Enchantments.UNBREAKING) ? AdvancedArmor.gliderUnbreakingTool(stack) : stack;
    }
}
