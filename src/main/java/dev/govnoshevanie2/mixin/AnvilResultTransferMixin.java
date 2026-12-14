package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.AnvilExperience;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Removes preview-only XP lore before quick-move copies a result into inventory. */
@Mixin(ItemCombinerMenu.class)
abstract class AnvilResultTransferMixin {
    @Inject(method = "quickMoveStack", at = @At("RETURN"))
    private void gv2$restorePreviewLoreWhenNotMoved(Player player, int slot,
            CallbackInfoReturnable<ItemStack> result) {
        if (slot != 2 || !((Object) this instanceof AnvilExperience.Menu menu)) return;
        ItemStack preview = ((ItemCombinerMenu) (Object) this).getSlot(2).getItem();
        if (!preview.isEmpty()) menu.refreshExperienceTooltip(preview);
    }

    @Inject(method = "quickMoveStack", at = @At("HEAD"))
    private void gv2$removePreviewLoreBeforeQuickMove(Player player, int slot,
            CallbackInfoReturnable<ItemStack> result) {
        if (slot != 2 || !((Object) this instanceof AnvilExperience.Menu menu)) return;
        ItemStack preview = ((ItemCombinerMenu) (Object) this).getSlot(2).getItem();
        if (!preview.isEmpty()) menu.restoreExperienceTooltip(preview);
    }
}
