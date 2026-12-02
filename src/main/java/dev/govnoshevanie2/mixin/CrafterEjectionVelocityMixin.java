package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.MachineInventory;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DefaultDispenseItemBehavior.class)
abstract class CrafterEjectionVelocityMixin {
    @WrapOperation(method = "spawnItem", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/item/ItemEntity;setDeltaMovement(DDD)V"))
    private static void govnoshevanie2$halveCraftedVelocity(ItemEntity item, double x, double y,
                                                          double z, Operation<Void> original) {
        if (MachineInventory.isCrafterEjection()) original.call(item, x * .5, y * .5, z * .5);
        else original.call(item, x, y, z);
    }
}
