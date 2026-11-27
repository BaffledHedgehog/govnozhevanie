package dev.govnoshevanie2.mixin;

import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(ItemEnchantments.Mutable.class)
public abstract class ItemEnchantmentsMutableMixin {
    @ModifyConstant(method = "set", constant = @org.spongepowered.asm.mixin.injection.Constant(intValue = 255))
    private int govnoshevanie2$allowMutableSetHighLevels(int max) { return Integer.MAX_VALUE; }

    @ModifyConstant(method = "upgrade", constant = @org.spongepowered.asm.mixin.injection.Constant(intValue = 255))
    private int govnoshevanie2$allowMutableUpgradeHighLevels(int max) { return Integer.MAX_VALUE; }
}
