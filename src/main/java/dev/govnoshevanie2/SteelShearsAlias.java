package dev.govnoshevanie2;

import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Bridges vanilla shears identity checks to the registered steel shears item. */
public final class SteelShearsAlias {
    private SteelShearsAlias() { }

    public static boolean isShears(ItemStack stack, Object expected) {
        return stack.is((Item) expected)
                || (expected == Items.SHEARS && stack.getItem() instanceof SteelShearsItem);
    }
}
