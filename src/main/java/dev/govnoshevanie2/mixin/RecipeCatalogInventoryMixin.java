package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.RecipeCatalog;
import net.minecraft.advancements.triggers.InventoryChangeTrigger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reconcile the whole carried inventory, not only the stack in the changed slot. */
@Mixin(InventoryChangeTrigger.class)
abstract class RecipeCatalogInventoryMixin {
    @Inject(method = "trigger(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/item/ItemStack;)V", at = @At("TAIL"))
    private void gv2$inventoryCatalogue(ServerPlayer player, Inventory inventory, ItemStack stack, CallbackInfo ci) {
        RecipeCatalog.queue(player);
    }
}
