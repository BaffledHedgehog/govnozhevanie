package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.BundleContents;

/** Keeps real counts and native stack components; the vanilla fullness bar is approximate. */
public final class FimozPresentation {
    private FimozPresentation() {}
    public static BundleContents view(ItemStack owner, PacketContext context, HolderLookup.Provider lookup) {
        var source = owner.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
        var rows = source.itemCopies().map(real -> ItemStackTemplate.fromStack(
                PolymerItemUtils.getPolymerItemStack(real, context, lookup))).toList();
        var editor = new BundleContents(rows).asMutable();
        int selected = source.getSelectedItemIndex();
        if (selected >= 0) editor.toggleSelectedItem(selected);
        return editor.toImmutable();
    }
}
