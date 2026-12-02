package dev.govnoshevanie2.mixin;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.ticks.ContainerSingleItem;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(JukeboxBlockEntity.class)
abstract class JukeboxStackSafetyMixin implements ContainerSingleItem {
    @Inject(method = "splitTheItem", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$splitRequestedAmount(int amount, CallbackInfoReturnable<ItemStack> cir) {
        JukeboxBlockEntity jukebox = (JukeboxBlockEntity) (Object) this;
        ItemStack stored = jukebox.getTheItem();
        ItemStack removed = stored.split(amount);
        if (removed.isEmpty()) {
            cir.setReturnValue(removed);
            return;
        }
        if (stored.isEmpty()) jukebox.setTheItem(ItemStack.EMPTY);
        else jukebox.setChanged();
        cir.setReturnValue(removed);
    }

    /** Native popOut removes the whole record, unlike Container.removeItem(slot, amount). */
    @Override public ItemStack removeTheItem() {
        var jukebox = (JukeboxBlockEntity)(Object)this;
        ItemStack stored = jukebox.getTheItem();
        jukebox.setTheItem(ItemStack.EMPTY);
        return stored;
    }
}
