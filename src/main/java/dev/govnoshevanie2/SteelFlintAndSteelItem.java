package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Unit;
import net.minecraft.world.item.*;

/** Native ignition, including portals, TNT and dispenser use, without wear. */
public final class SteelFlintAndSteelItem extends FlintAndSteelItem implements PolymerItem {
    SteelFlintAndSteelItem(Properties properties) {
        super(properties.stacksTo(1).component(DataComponents.UNBREAKABLE,Unit.INSTANCE));
    }
    @Override public Item getPolymerItem(ItemStack stack,PacketContext context){return Items.FLINT_AND_STEEL;}
    @Override public Identifier getPolymerItemModel(ItemStack stack,PacketContext context,HolderLookup.Provider lookup){
        return Govnoshevanie2.id("steel_flint_and_steel");
    }
}
