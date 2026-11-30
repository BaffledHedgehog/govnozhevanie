package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;

/** Vanilla banner-capable shield with explosions removed from its bypass damage types. */
public final class SteelShieldItem extends ShieldItem implements PolymerItem {
    public SteelShieldItem(Properties properties) { super(properties); }

    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return Items.SHIELD; }
    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Govnoshevanie2.id("steel_shield");
    }
}
