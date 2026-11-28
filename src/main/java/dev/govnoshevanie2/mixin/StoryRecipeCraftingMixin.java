package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.StoryRecipeMigration;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keep the two instruction-gated recipes out of manual crafting until their book is used. */
@Mixin(CraftingMenu.class)
public abstract class StoryRecipeCraftingMixin {
    @Redirect(method = "slotChangedCraftingGrid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/ResultContainer;setRecipeUsed(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/crafting/RecipeHolder;)Z"))
    private static boolean govnoshevanie2$requireKnowledgeBook(ResultContainer result, ServerPlayer player,
                                                                 RecipeHolder<?> recipe) {
        if (!StoryRecipeMigration.mayCraft(player, recipe)) {
            return false;
        }
        return result.setRecipeUsed(player, recipe);
    }
}
