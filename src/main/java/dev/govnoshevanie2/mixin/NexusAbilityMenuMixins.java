package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusAbilityTriggers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Native result taking, including shift clicking; no substitute recipes or menu actions. */
public final class NexusAbilityMenuMixins {
    private NexusAbilityMenuMixins() {}
    @Mixin(FurnaceResultSlot.class)
    public static abstract class Furnace {
        @Inject(method = "onTake", at = @At("HEAD"))
        private void gv2$smelt(Player player, ItemStack result, CallbackInfo ci) {
            NexusAbilityTriggers.operation("smelt", player, result);
        }
    }
    @Mixin(AnvilMenu.class)
    public static abstract class Anvil {
        @Inject(method = "onTake", at = @At("HEAD"))
        private void gv2$anvil(Player player, ItemStack result, CallbackInfo ci) {
            NexusAbilityTriggers.operation("anvil", player, result);
            ItemStack input = ((AnvilMenu)(Object)this).getSlot(0).getItem();
            if (input.is(result.getItem()) && result.getDamageValue() < input.getDamageValue())
                NexusAbilityTriggers.operation("repair", player, result);
        }
    }
    @Mixin(SmithingMenu.class)
    public static abstract class Smithing {
        @Inject(method = "onTake", at = @At("HEAD"))
        private void gv2$smith(Player player, ItemStack result, CallbackInfo ci) {
            NexusAbilityTriggers.operation("smithing", player, result);
        }
    }
    @Mixin(EnchantmentMenu.class)
    public static abstract class Enchanting {
        @Inject(method = "clickMenuButton", at = @At("RETURN"))
        private void gv2$enchant(Player player, int option, CallbackInfoReturnable<Boolean> cir) {
            if (cir.getReturnValue()) NexusAbilityTriggers.operation("enchant", player, ((EnchantmentMenu)(Object)this).getSlot(0).getItem());
        }
    }
}
