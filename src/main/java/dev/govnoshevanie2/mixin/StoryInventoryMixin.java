package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.StoryLoot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Inventory.class)
abstract class StoryInventoryMixin {
    @Shadow @Final public Player player;

    @Inject(method = "setItem", at = @At("HEAD"))
    private void govnoshevanie2$foundJournal(int slot, ItemStack stack, CallbackInfo ci) {
        StoryLoot.inventoryItem(player, stack);
    }

    @WrapMethod(method = "add(ILnet/minecraft/world/item/ItemStack;)Z")
    private boolean govnoshevanie2$pickedUpJournal(int slot, ItemStack stack, Operation<Boolean> original) {
        net.minecraft.world.item.Item item = stack.getItem();
        boolean journal = StoryLoot.isJournal(stack);
        boolean added = original.call(slot, stack);
        if (journal && added && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) StoryLoot.found(serverPlayer, item);
        return added;
    }
}
