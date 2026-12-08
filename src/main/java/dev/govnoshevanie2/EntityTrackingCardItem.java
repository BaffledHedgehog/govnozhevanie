package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A revoked card is removed as soon as its holder's inventory ticks. */
public final class EntityTrackingCardItem extends SimplePolymerItem {
    public EntityTrackingCardItem(Properties properties) { super(properties, Items.PAPER, true); }

    @Override public void inventoryTick(ItemStack stack, ServerLevel level, Entity holder, EquipmentSlot slot) {
        SurveillanceCameras.pruneRevoked(stack, level.getServer());
    }
}
