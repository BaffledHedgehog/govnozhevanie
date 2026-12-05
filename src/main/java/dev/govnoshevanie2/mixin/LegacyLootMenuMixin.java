package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.LegacyLootEnchantments;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.function.Supplier;

/** Repair live changed stacks before native listener, remote-cache and packet snapshots are copied. */
@Mixin(AbstractContainerMenu.class)
abstract class LegacyLootMenuMixin {
    @Inject(method = "triggerSlotListeners", at = @At(value = "INVOKE", target = "Ljava/util/function/Supplier;get()Ljava/lang/Object;"))
    private void gv2$legacyChangedSlot(int index, ItemStack stack, Supplier<ItemStack> copy, CallbackInfo ci) {
        if (LegacyLootEnchantments.repair(stack)) ((AbstractContainerMenu) (Object) this).getSlot(index).setChanged();
    }

    @Inject(method = "setCarried", at = @At("HEAD"))
    private void gv2$legacyCursor(ItemStack stack, CallbackInfo ci) { LegacyLootEnchantments.repair(stack); }
}
