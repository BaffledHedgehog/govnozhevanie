package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;

/** Native bundle interactions, contents, selection and destruction; only its capacity differs. */
public final class FimozItem extends BundleItem implements PolymerItem {
    public FimozItem(Properties properties) {
        super(properties.stacksTo(1).component(DataComponents.BUNDLE_CONTENTS, FimozBundleCapacity.empty()));
    }
    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return Items.BUNDLE; }
    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Govnoshevanie2.id("fimoz");
    }
    @Override public void modifyBasePolymerItemStack(ItemStack output, ItemStack original,
            PacketContext context, HolderLookup.Provider lookup) {
        output.set(DataComponents.BUNDLE_CONTENTS, FimozPresentation.view(original, context, lookup));
    }
}
