package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Conveyors;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ordinary, enhanced and minecart hopper intakes share the native entity-transfer entry point. */
@Mixin(HopperBlockEntity.class)
abstract class ConveyorHopperPickupMixin {
    @Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z",
            at = @At("HEAD"), cancellable = true)
    private static void gv2$respectConveyorOutput(Container collector, ItemEntity item,
                                                 CallbackInfoReturnable<Boolean> cir) {
        if (!Conveyors.mayHopperCollect(collector, item)) cir.setReturnValue(false);
    }
}
