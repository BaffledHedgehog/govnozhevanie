package dev.govnoshevanie2.mixin;

import net.minecraft.world.item.enchantment.ItemEnchantments;
import dev.govnoshevanie2.NexusEnchantments;
import net.minecraft.core.Holder;
import net.minecraft.world.item.enchantment.Enchantment;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(ItemEnchantments.Mutable.class)
public abstract class ItemEnchantmentsMutableMixin {
    @Shadow @Final private Object2IntOpenHashMap<Holder<Enchantment>> enchantments;
    @ModifyVariable(method={"getLevel","set","upgrade"},at=@At("HEAD"),argsOnly=true)
    private Holder<Enchantment> nexus$reference(Holder<Enchantment> requested){return NexusEnchantments.canonical(enchantments,requested);}
    @ModifyConstant(method = "set", constant = @org.spongepowered.asm.mixin.injection.Constant(intValue = 255))
    private int govnoshevanie2$allowMutableSetHighLevels(int max) { return Integer.MAX_VALUE; }

    @ModifyConstant(method = "upgrade", constant = @org.spongepowered.asm.mixin.injection.Constant(intValue = 255))
    private int govnoshevanie2$allowMutableUpgradeHighLevels(int max) { return Integer.MAX_VALUE; }
}
