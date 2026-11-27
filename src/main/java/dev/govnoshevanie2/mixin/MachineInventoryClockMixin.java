package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ElapsedMachine;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BaseContainerBlockEntity.class)
public abstract class MachineInventoryClockMixin {
    @Inject(method = "getItem", at = @At("HEAD"))
    private void govnoshevanie2$beforeGetItem(int slot, CallbackInfoReturnable<ItemStack> cir) {
        if ((Object)this instanceof ElapsedMachine machine) machine.catchUpBeforeInteraction();
    }

    @Inject(method = "removeItem", at = @At("HEAD"))
    private void govnoshevanie2$beforeRemoveItem(int slot, int amount, CallbackInfoReturnable<ItemStack> cir) {
        if ((Object)this instanceof ElapsedMachine machine) machine.catchUpBeforeInteraction();
    }

    @Inject(method = "removeItemNoUpdate", at = @At("HEAD"))
    private void govnoshevanie2$beforeRemoveItemNoUpdate(int slot, CallbackInfoReturnable<ItemStack> cir) {
        if ((Object)this instanceof ElapsedMachine machine) machine.catchUpBeforeInteraction();
    }

    @Inject(method = "setItem", at = @At("HEAD"))
    private void govnoshevanie2$beforeSetItem(int slot, ItemStack stack, CallbackInfo ci) {
        if ((Object)this instanceof ElapsedMachine machine) machine.catchUpBeforeInteraction();
    }

    @Inject(method = "clearContent", at = @At("HEAD"))
    private void govnoshevanie2$beforeClearContent(CallbackInfo ci) {
        if ((Object)this instanceof ElapsedMachine machine) machine.catchUpBeforeInteraction();
    }
}
