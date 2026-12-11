package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.AnvilExperience;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LevelEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Objects;
import java.util.function.BiConsumer;

@Mixin(AnvilMenu.class)
abstract class AnvilExperienceMixin extends net.minecraft.world.inventory.ItemCombinerMenu implements AnvilExperience.Menu {
    @Shadow @Final private DataSlot cost;
    @Shadow private boolean onlyRenaming;
    @Shadow private int repairItemCountCost;
    @Unique private long gv2$price;
    @Unique private boolean gv2$takingRename;
    @Unique private int gv2$takingRepairCount;

    protected AnvilExperienceMixin(net.minecraft.world.inventory.MenuType<?> type, int id,
            net.minecraft.world.entity.player.Inventory inventory,
            net.minecraft.world.inventory.ContainerLevelAccess access,
            net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition definition) {
        super(type, id, inventory, access, definition);
    }

    @ModifyExpressionValue(method = "createResult", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/DataSlot;get()I"))
    private int gv2$noLevelLimit(int value) { return Math.min(value, 39); }

    @ModifyExpressionValue(method = "createResult", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/Container;getItem(I)Lnet/minecraft/world/item/ItemStack;", ordinal = 0))
    private net.minecraft.world.item.ItemStack gv2$oneCombinedItem(net.minecraft.world.item.ItemStack input) {
        return input.getCount() > 1 && !inputSlots.getItem(1).isEmpty() ? input.copyWithCount(1) : input;
    }

    @Inject(method="createResult",at=@At("HEAD"))
    private void gv2$repairLegacyInputs(CallbackInfo ci) {
        dev.govnoshevanie2.LegacyLootEnchantments.repair(inputSlots.getItem(0));
        dev.govnoshevanie2.LegacyLootEnchantments.repair(inputSlots.getItem(1));
    }

    @WrapOperation(method="createResult",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;setEnchantments(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/enchantment/ItemEnchantments;)V"))
    private void gv2$markCombinedEnchantments(net.minecraft.world.item.ItemStack result,
            net.minecraft.world.item.enchantment.ItemEnchantments enchantments,Operation<Void> original) {
        original.call(result,enchantments);
        dev.govnoshevanie2.LegacyLootEnchantments.markAnvilResult(result);
    }

    @WrapOperation(method="createResult",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/Enchantment;getMaxLevel()I"))
    private int gv2$preserveEnchantLimit(net.minecraft.world.item.enchantment.Enchantment enchantment,Operation<Integer> original) {
        var stack=inputSlots.getItem(0);
        int limit=dev.govnoshevanie2.AdvancedArmor.isPiece(stack)?dev.govnoshevanie2.AdvancedArmor.enchantLimit(stack,enchantment):original.call(enchantment);
        // Keep native compatibility and merge rules, but never downgrade an existing level.
        return Math.max(limit,Math.max(gv2$inputEnchantLevel(stack,enchantment),
                gv2$inputEnchantLevel(inputSlots.getItem(1),enchantment)));
    }

    @Unique
    private static int gv2$inputEnchantLevel(net.minecraft.world.item.ItemStack stack,
            net.minecraft.world.item.enchantment.Enchantment enchantment) {
        for(var entry:net.minecraft.world.item.enchantment.EnchantmentHelper.getEnchantmentsForCrafting(stack).entrySet()) {
            if(entry.getKey().value()==enchantment)return entry.getIntValue();
        }
        return 0;
    }

    @Inject(method = "onTake", at = @At("HEAD"))
    private void gv2$rememberConsumption(Player player, net.minecraft.world.item.ItemStack result, CallbackInfo ci) {
        gv2$takingRename = onlyRenaming;
        gv2$takingRepairCount = repairItemCountCost;
    }

    @WrapOperation(method = "onTake", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/Container;setItem(ILnet/minecraft/world/item/ItemStack;)V"))
    private void gv2$consumeOnlyUsedItems(net.minecraft.world.Container inventory, int slot,
            net.minecraft.world.item.ItemStack replacement, Operation<Void> original) {
        if (!gv2$takingRename && replacement.isEmpty() && (slot == 0 || slot == 1 && gv2$takingRepairCount == 0)) {
            var input = inventory.getItem(slot);
            if (input.getCount() > 1) replacement = input.copyWithCount(input.getCount() - 1);
        }
        original.call(inventory, slot, replacement);
    }

    @ModifyExpressionValue(method = {"createResult", "setItemName"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/chat/Component;literal(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;"))
    private net.minecraft.network.chat.MutableComponent gv2$plainRenamedItem(net.minecraft.network.chat.MutableComponent name) {
        return name.withStyle(style -> style.withItalic(false));
    }

    @Inject(method = "createResult", at = @At("TAIL"))
    private void gv2$pointPrice(CallbackInfo callback) {
        var menu = (AnvilMenu) (Object) this;
        var input = menu.getSlot(0).getItem();
        var output = menu.getSlot(2).getItem();
        if (onlyRenaming && !output.isEmpty()) output.setCount(input.getCount());
        boolean rename = !Objects.equals(input.get(DataComponents.CUSTOM_NAME), output.get(DataComponents.CUSTOM_NAME));
        int levels = output.isEmpty() || onlyRenaming ? 0 : Math.max(0, cost.get() - (rename ? 1 : 0));
        gv2$price = AnvilExperience.pointsAtLevel(levels);
        // The client uses this synchronized property as a hard GUI lock at 40,
        // even though the server accepts the operation and charges absolute XP.
        // Keep the advertised amount below that UI-only threshold; gv2$price
        // retains the full point cost and mayPickup remains the authority.
        cost.set(Math.min(levels, 39));
    }

    @Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
    private void gv2$affordability(Player user, boolean hasStack, CallbackInfoReturnable<Boolean> result) {
        result.setReturnValue(((AnvilMenu) (Object) this).getSlot(2).hasItem()
                && AnvilExperience.canPay(user, gv2$price));
    }

    @WrapOperation(method = "onTake", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;giveExperienceLevels(I)V"))
    private void gv2$chargePoints(Player user, int ignored, Operation<Void> original) {
        AnvilExperience.pay(user, gv2$price);
    }

    @WrapOperation(method = "onTake", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/ContainerLevelAccess;execute(Ljava/util/function/BiConsumer;)V"))
    private void gv2$skipRenameDamage(ContainerLevelAccess access, BiConsumer<Level, BlockPos> action,
            Operation<Void> original) {
        if (gv2$takingRename) access.execute((level, pos) -> level.levelEvent(LevelEvent.SOUND_ANVIL_USED, pos, 0));
        else original.call(access, action);
    }

    @Override public long experiencePrice() { return gv2$price; }

}
