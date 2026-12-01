package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.AnvilExperience;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EnchantmentMenu.class)
abstract class EnchantmentExperienceMixin {
    @WrapOperation(method = "lambda$clickMenuButton$0", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;onEnchantmentPerformed(Lnet/minecraft/world/item/ItemStack;I)V"))
    private void gv2$chargeOfferPoints(Player player, ItemStack enchantedItem, int nativeLevelsCharged,
                                       Operation<Void> original, @Local(argsOnly = true, ordinal = 0) int offerIndex) {
        EnchantmentMenu menu = (EnchantmentMenu) (Object) this;
        int requiredLevel = menu.costs[offerIndex];
        original.call(player, enchantedItem, 0);
        AnvilExperience.pay(player, gv2$offerPrice(requiredLevel, nativeLevelsCharged));
    }

    @Unique private static long gv2$offerPrice(int requiredLevel, int nativeLevelsCharged) {
        return AnvilExperience.pointsAtLevel(requiredLevel)
                - AnvilExperience.pointsAtLevel(Math.max(0, requiredLevel - nativeLevelsCharged));
    }
}
