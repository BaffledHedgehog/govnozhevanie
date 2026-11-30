package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Fishing rod with vanilla casting/reeling and enchantment behavior, without durability. */
public final class SteelFishingRodItem extends FishingRodItem implements PolymerItem {
    public SteelFishingRodItem(Properties properties) { super(properties); }

    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return Items.FISHING_ROD; }
    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Govnoshevanie2.id("steel_fishing_rod");
    }
}
