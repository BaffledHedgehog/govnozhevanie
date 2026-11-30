package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Content;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Lets vanilla fishing hooks recognize the Polymer steel rod in either hand. */
@Mixin(FishingHook.class)
abstract class SteelFishingHookMixin {
    @Redirect(method = "shouldStopFishing", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Ljava/lang/Object;)Z"))
    private boolean govnoshevanie2$recognizeSteelRod(ItemStack stack, Object expectedItem) {
        return stack.is((net.minecraft.world.item.Item) expectedItem) || stack.is(Content.STEEL_EQUIPMENT.get("steel_fishing_rod"));
    }
}
