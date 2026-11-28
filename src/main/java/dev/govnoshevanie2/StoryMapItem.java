package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;

/** Uses the native filled-map model and client representation for a map-themed item. */
public final class StoryMapItem extends net.minecraft.world.item.MapItem implements PolymerItem {
    public StoryMapItem(Properties properties) {
        super(properties.stacksTo(64));
    }

    @Override
    public Item getPolymerItem(ItemStack stack, PacketContext context) {
        return Items.FILLED_MAP;
    }

    @Override
    public void modifyBasePolymerItemStack(ItemStack client, ItemStack original, PacketContext context,
            HolderLookup.Provider registries) {
        client.set(DataComponents.MAX_STACK_SIZE, 64);
    }

    @Override
    public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Identifier.withDefaultNamespace("filled_map");
    }
}
