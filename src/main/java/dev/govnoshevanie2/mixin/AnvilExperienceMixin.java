package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.AnvilExperience;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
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
    @Unique private long gv2$announced = -1;
    @Unique private boolean gv2$affordable;
    @Unique private int gv2$nextAnnouncement;
    @Unique private boolean gv2$clientPriceDirty;

    protected AnvilExperienceMixin(net.minecraft.world.inventory.MenuType<?> type, int id,
            net.minecraft.world.entity.player.Inventory inventory,
            net.minecraft.world.inventory.ContainerLevelAccess access,
            net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition definition) {
        super(type, id, inventory, access, definition);
    }

    @ModifyExpressionValue(method = "createResult", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/DataSlot;get()I"))
    private int gv2$noLevelLimit(int value) { return Math.min(value, 39); }

    @Inject(method = "createResult", at = @At("TAIL"))
    private void gv2$pointPrice(CallbackInfo callback) {
        var menu = (AnvilMenu) (Object) this;
        var input = menu.getSlot(0).getItem();
        var output = menu.getSlot(2).getItem();
        boolean rename = !Objects.equals(input.get(DataComponents.CUSTOM_NAME), output.get(DataComponents.CUSTOM_NAME));
        gv2$price = output.isEmpty() || onlyRenaming ? 0
                : AnvilExperience.pointsAtLevel(Math.max(0, cost.get() - (rename ? 1 : 0)));
        // The vanilla screen otherwise hard-codes both level charging and the 40-level warning.
        // Clicks are still sent at zero: only the server authorizes and synchronizes extraction.
        cost.set(0);
        gv2$clientPriceDirty = true;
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

    @Override public void updateExperiencePrice() {
        if (!(player instanceof ServerPlayer user) || user.containerMenu != (Object) this) return;
        // Publish after native input-slot updates, whose client prediction recalculates a level price.
        if (gv2$clientPriceDirty) {
            user.connection.send(new net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket(
                    ((AnvilMenu) (Object) this).containerId, 0, 0));
            gv2$clientPriceDirty = false;
        }
        boolean affordable = AnvilExperience.canPay(user, gv2$price);
        if (gv2$announced == gv2$price && gv2$affordable == affordable && user.tickCount < gv2$nextAnnouncement) return;
        gv2$announced = gv2$price; gv2$affordable = affordable; gv2$nextAnnouncement = user.tickCount + 20;
        Component text = ((AnvilMenu) (Object) this).getSlot(2).hasItem()
                ? Component.translatable("text.govnoshevanie2.anvil.points", gv2$price)
                    .withStyle(affordable ? ChatFormatting.GREEN : ChatFormatting.RED)
                : Component.empty();
        user.connection.send(new net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket(text));
    }
}
