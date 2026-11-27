package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/** Polymer retains the full server component in its normal reversible stack payload. */
public final class EnchantmentLevels {
    private EnchantmentLevels() {}

    public static void initialize() {
        PolymerItemUtils.CONTEXT_ITEM_CHECK.register((stack, context) -> hasHighLevels(stack));
    }

    public static boolean hasHighLevels(ItemInstance stack) {
        return aboveWireLimit(stack.get(DataComponents.ENCHANTMENTS))
                || aboveWireLimit(stack.get(DataComponents.STORED_ENCHANTMENTS));
    }

    private static boolean aboveWireLimit(ItemEnchantments enchantments) {
        if (enchantments == null || enchantments.isEmpty()) return false;
        for (var entry : enchantments.entrySet()) if (entry.getIntValue() > 255) return true;
        return false;
    }
}
