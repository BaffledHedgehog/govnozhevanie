package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ShoeCoversItem;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shift-click can put a copy of equipped armor directly into a storage slot. */
@Mixin(Slot.class)
abstract class ShoeCoversSlotMixin {
    @Inject(method = "set", at = @At("HEAD"))
    private void gv2$shoeStorage(ItemStack stack, CallbackInfo ci) {
        var slot = (Slot) (Object) this;
        ShoeCoversItem.normalize(stack, slot.container instanceof Inventory
                && Inventory.EQUIPMENT_SLOT_MAPPING.get(slot.getContainerSlot()) == EquipmentSlot.FEET);
    }
}
