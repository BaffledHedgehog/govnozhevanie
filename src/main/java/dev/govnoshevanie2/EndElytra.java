package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Temporary removal from End displays, covering new structures and saved entities on load. */
final class EndElytra {
    private EndElytra() {}

    static void initialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!level.dimension().equals(Level.END)) return;
            if (entity instanceof ItemFrame frame && frame.getItem().is(Items.ELYTRA))
                frame.setItem(ItemStack.EMPTY, false);
            else if (entity instanceof ArmorStand stand && stand.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA))
                stand.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        });
    }
}
