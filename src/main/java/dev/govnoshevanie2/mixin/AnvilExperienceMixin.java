package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.AnvilExperience;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.ItemLore;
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
    @Shadow private String itemName;
    @Unique private long gv2$price;
    @Unique private int gv2$nativeLevelCost;
    @Unique private ItemLore gv2$originalLore;
    @Unique private int gv2$resultCalculationDepth;
    @Unique private boolean gv2$takingRename;
    @Unique private int gv2$takingRepairCount;

    protected AnvilExperienceMixin(net.minecraft.world.inventory.MenuType<?> type, int id,
            net.minecraft.world.entity.player.Inventory inventory,
            net.minecraft.world.inventory.ContainerLevelAccess access,
            net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition definition) {
        super(type, id, inventory, access, definition);
    }

    // Let native result calculation retain operations above 39; pointPrice restores
    // the true native requirement to the synchronized DataSlot before the menu updates.
    @ModifyExpressionValue(method = "createResult", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/DataSlot;get()I"))
    private int gv2$noLevelLimit(int value) { return Math.min(value, 39); }

    @ModifyExpressionValue(method = "createResult", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/Container;getItem(I)Lnet/minecraft/world/item/ItemStack;", ordinal = 0))
    private net.minecraft.world.item.ItemStack gv2$oneCombinedItem(net.minecraft.world.item.ItemStack input) {
        return input.getCount() > 1 && !inputSlots.getItem(1).isEmpty() ? input.copyWithCount(1) : input;
    }

    @Inject(method="createResult",at=@At("HEAD"),cancellable=true)
    private void gv2$repairLegacyInputs(CallbackInfo ci) {
        gv2$resultCalculationDepth++;
        var oldPreview = getSlot(2).getItem();
        if (!oldPreview.isEmpty()) restoreExperienceTooltip(oldPreview);
        dev.govnoshevanie2.LegacyLootEnchantments.repair(inputSlots.getItem(0));
        dev.govnoshevanie2.LegacyLootEnchantments.repair(inputSlots.getItem(1));
        var target = inputSlots.getItem(0);
        var donor = inputSlots.getItem(1);
        if (!donor.isEmpty() && (dev.govnoshevanie2.ArtifactItems.isArtifact(target)
                || dev.govnoshevanie2.ArtifactItems.isArtifact(donor))) {
            var result = dev.govnoshevanie2.ArtifactItems.merge(target, donor);
            if (!result.isEmpty()) {
                if (itemName == null || net.minecraft.util.StringUtil.isBlank(itemName)) {
                    if (target.has(DataComponents.CUSTOM_NAME)) result.remove(DataComponents.CUSTOM_NAME);
                } else if (!itemName.equals(target.getHoverName().getString())) {
                    result.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal(itemName)
                            .withStyle(style -> style.withItalic(false)));
                }
            }
            onlyRenaming = false;
            repairItemCountCost = 1;
            cost.set(result.isEmpty() ? 0 : 1 + (!Objects.equals(target.get(DataComponents.CUSTOM_NAME), result.get(DataComponents.CUSTOM_NAME)) ? 1 : 0));
            resultSlots.setItem(0, result);
            // A cancelled HEAD bypasses the native returns and their injections.
            // Use the same price/lore path and the native onTake consumption.
            gv2$finishResultCalculation(ci);
            gv2$pointPrice(ci);
            ci.cancel();
        }
    }

    @Inject(method = "createResult", at = @At("RETURN"))
    private void gv2$finishResultCalculation(CallbackInfo ci) {
        gv2$resultCalculationDepth = Math.max(0, gv2$resultCalculationDepth - 1);
        if (gv2$resultCalculationDepth == 0 && !getSlot(2).hasItem()
                && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer
                && serverPlayer.containerMenu == this) {
            // Invalid-material early returns bypass pointPrice's final resync.
            // A vanilla carrier can predict a repair (steel and iron both use
            // iron_ingot), even when our authoritative result stayed empty.
            // Resend once per calculation, including unchanged empty results.
            broadcastFullState();
        }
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
        restoreExperienceTooltip(result);
        var preview = getSlot(2).getItem();
        if (!preview.isEmpty()) restoreExperienceTooltip(preview);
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
        gv2$nativeLevelCost = levels;
        gv2$price = AnvilExperience.pointsAtLevel(levels);
        // The native client permits result pickup when its level meets this value,
        // even though it labels costs >= 40 as "Too Expensive". Keep the actual
        // native level requirement synchronized so an unaffordable preview cannot
        // be predicted and then rejected by the server's absolute-point check.
        gv2$projectWireCost();
        if (!output.isEmpty()) {
            gv2$originalLore = output.get(DataComponents.LORE);
            output.set(DataComponents.LORE, (gv2$originalLore == null ? ItemLore.EMPTY : gv2$originalLore)
                    .withLineAdded(dev.govnoshevanie2.Content.description(
                            "text.govnoshevanie2.anvil.xp_cost", gv2$price)));
        } else {
            gv2$originalLore = null;
        }
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer
                && serverPlayer.containerMenu == this) {
            // The final cost can equal DataSlot's remote default (zero), so normal
            // change detection may send no update for a client-side native 1.
            // This event-driven menu resync includes the finalized data and cursor.
            broadcastFullState();
        }
    }

    @Override public void broadcastChanges() {
        if (gv2$resultCalculationDepth == 0) gv2$projectWireCost();
        super.broadcastChanges();
    }

    @Unique
    private void gv2$projectWireCost() {
        if (!getSlot(2).hasItem()) {
            if (cost.get() != 0) cost.set(0);
            return;
        }
        int wireCost = gv2$nativeLevelCost;
        if (wireCost > Short.MAX_VALUE) {
            // Container data values are signed shorts on the wire. A payable offer
            // can safely project to the maximum because affordability implies the
            // player's level is at least the true native requirement; an unpayable
            // offer uses zero to prevent local client prediction.
            wireCost = AnvilExperience.canPay(player, gv2$price) ? Short.MAX_VALUE : 0;
        }
        if (cost.get() != wireCost) cost.set(wireCost);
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

    @Override public void restoreExperienceTooltip(net.minecraft.world.item.ItemStack stack) {
        if (gv2$originalLore == null) stack.remove(DataComponents.LORE);
        else stack.set(DataComponents.LORE, gv2$originalLore);
    }

    @Override public void refreshExperienceTooltip(net.minecraft.world.item.ItemStack stack) {
        restoreExperienceTooltip(stack);
        var lore = stack.get(DataComponents.LORE);
        stack.set(DataComponents.LORE, (lore == null ? ItemLore.EMPTY : lore)
                .withLineAdded(dev.govnoshevanie2.Content.description(
                        "text.govnoshevanie2.anvil.xp_cost", gv2$price)));
    }

}
