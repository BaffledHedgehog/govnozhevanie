package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.StackAndStairs;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SingleItemRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Modify the shared output template, including the native recipe-book display. */
@Mixin({ShapedRecipe.class, ShapelessRecipe.class, SingleItemRecipe.class})
abstract class StairsOutputMixin {
    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true)
    private static ItemStackTemplate govnoshevanie2$eightStairs(ItemStackTemplate result) {
        return StackAndStairs.stairsCraftingResult(result);
    }
}
