package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import java.util.List;

/** The shared portal plane receives a viewer-specific winding anchor during projection. */
public final class NexusPortalMaterialItem extends SimplePolymerItem {
    public NexusPortalMaterialItem(Item.Properties properties){super(properties,Items.AMETHYST_SHARD,true);}

    @Override public void modifyBasePolymerItemStack(ItemStack client,ItemStack original,PacketContext context,HolderLookup.Provider lookup) {
        var profile=context==null?null:context.get(PacketContext.GAME_PROFILE);
        var data=client.getOrDefault(DataComponents.CUSTOM_MODEL_DATA,CustomModelData.EMPTY);
        client.set(DataComponents.CUSTOM_MODEL_DATA,new CustomModelData(data.floats(),data.flags(),data.strings(),
                List.of(NexusPortalView.color(profile==null?null:profile.id()))));
    }
}
