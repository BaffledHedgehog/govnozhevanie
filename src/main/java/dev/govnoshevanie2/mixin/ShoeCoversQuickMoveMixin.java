package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.ShoeCoversItem;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

/** Native shift-click must compare the unworn form before trying an existing partial stack. */
@Mixin(InventoryMenu.class)
abstract class ShoeCoversQuickMoveMixin {
    @WrapMethod(method = "quickMoveStack")
    private ItemStack gv2$shoeShiftClick(Player player, int index, Operation<ItemStack> original) {
        var menu = (InventoryMenu) (Object) this;
        if (index < 0 || index >= menu.slots.size()) return original.call(player, index);
        var slot = menu.getSlot(index);
        if (!(slot.container instanceof Inventory)
                || Inventory.EQUIPMENT_SLOT_MAPPING.get(slot.getContainerSlot()) != EquipmentSlot.FEET
                || !ShoeCoversItem.isPair(slot.getItem())) return original.call(player, index);
        ShoeCoversItem.normalize(slot.getItem(), false);
        try { return original.call(player, index); }
        finally { ShoeCoversItem.normalize(slot.getItem(), true); }
    }
}
