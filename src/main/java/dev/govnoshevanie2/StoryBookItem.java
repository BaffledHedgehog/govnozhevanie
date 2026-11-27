package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.WrittenBookItem;

/** One native written-book implementation for all translated story journals. */
public final class StoryBookItem extends WrittenBookItem implements PolymerItem {
    public StoryBookItem(Properties properties) { super(properties); }
    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return Items.WRITTEN_BOOK; }
    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Identifier.withDefaultNamespace("written_book");
    }
}
