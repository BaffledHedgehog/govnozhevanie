package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.SteelShearsItem;
import net.minecraft.advancements.predicates.ItemPredicate;
import net.minecraft.core.HolderSet;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Preserves vanilla match_tool loot predicates without changing item holder identity. */
@Mixin(ItemPredicate.class)
abstract class SteelShearsLootPredicateMixin {
    @Redirect(method = "test(Lnet/minecraft/world/item/ItemInstance;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemInstance;is(Lnet/minecraft/core/HolderSet;)Z"))
    private boolean govnoshevanie2$acceptSteelShears(ItemInstance stack, HolderSet<Item> items) {
        if (stack.is(items)) return true;
        return stack instanceof ItemStack itemStack && itemStack.getItem() instanceof SteelShearsItem
                && items.contains(Items.SHEARS.builtInRegistryHolder());
    }
}
