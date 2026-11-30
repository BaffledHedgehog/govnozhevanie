package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.AnvilExperience;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.DataSlot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Objects;

@Mixin(AnvilMenu.class)
abstract class AnvilExperienceMixin extends net.minecraft.world.inventory.ItemCombinerMenu implements AnvilExperience.Menu {
    @Shadow @Final private DataSlot cost;
    @Shadow private boolean onlyRenaming;
    @Unique private long gv2$price;

    protected AnvilExperienceMixin(net.minecraft.world.inventory.MenuType<?> type, int id,
            net.minecraft.world.entity.player.Inventory inventory,
            net.minecraft.world.inventory.ContainerLevelAccess access,
            net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition definition) {
        super(type, id, inventory, access, definition);
    }

    @ModifyExpressionValue(method = "createResult", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/DataSlot;get()I"))
    private int gv2$noLevelLimit(int value) { return Math.min(value, 39); }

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
        boolean rename = !Objects.equals(input.get(DataComponents.CUSTOM_NAME), output.get(DataComponents.CUSTOM_NAME));
        int levels = output.isEmpty() || onlyRenaming ? 0 : Math.max(0, cost.get() - (rename ? 1 : 0));
        gv2$price = AnvilExperience.pointsAtLevel(levels);
        // Preserve the native level requirement; only the actual charge uses absolute XP.
        cost.set(levels);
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

    @Override public long experiencePrice() { return gv2$price; }

}
