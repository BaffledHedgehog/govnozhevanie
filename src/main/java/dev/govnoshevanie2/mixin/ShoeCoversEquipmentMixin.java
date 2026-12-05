package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.ShoeCoversItem;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(EntityEquipment.class)
abstract class ShoeCoversEquipmentMixin {
    @WrapMethod(method = "set")
    private ItemStack gv2$shoeDurability(EquipmentSlot slot, ItemStack stack, Operation<ItemStack> original) {
        ShoeCoversItem.normalize(stack, slot == EquipmentSlot.FEET);
        ItemStack previous = original.call(slot, stack);
        if (previous != stack) ShoeCoversItem.normalize(previous, false);
        return previous;
    }
}
