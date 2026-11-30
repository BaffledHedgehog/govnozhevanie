package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.govnoshevanie2.Content;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShieldDecorationRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Extends vanilla banner decoration to steel shields while retaining native assembly/components. */
@Mixin(ShieldDecorationRecipe.class)
abstract class SteelShieldDecorationRecipeMixin {
    @Redirect(method = {"matches", "assemble"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/crafting/Ingredient;test(Lnet/minecraft/world/item/ItemStack;)Z",
            ordinal = 1))
    private boolean govnoshevanie2$acceptSteelShield(Ingredient target, ItemStack input) {
        return target.test(input) || input.is(Content.STEEL_EQUIPMENT.get("steel_shield"));
    }

    @ModifyReturnValue(method = "assemble", at = @At("RETURN"))
    private ItemStack govnoshevanie2$retainSteelShieldType(ItemStack result, CraftingInput input) {
        boolean steelTarget = false;
        for (int slot = 0; slot < input.size(); slot++) {
            if (input.getItem(slot).is(Content.STEEL_EQUIPMENT.get("steel_shield"))) {
                steelTarget = true;
                break;
            }
        }
        if (!steelTarget || result.isEmpty()) return result;
        ItemStack decoratedSteel = new ItemStack(Content.STEEL_EQUIPMENT.get("steel_shield"));
        decoratedSteel.applyComponents(result.getComponentsPatch());
        return decoratedSteel;
    }
}
