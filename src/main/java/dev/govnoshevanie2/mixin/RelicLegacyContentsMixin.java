package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.NexusArtifacts;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Compatibility is confined to old stored data; ordinary equipment still has limit one. */
public final class RelicLegacyContentsMixin {
    private RelicLegacyContentsMixin() {}
    @Mixin(ItemStack.class)
    public static abstract class SavedStacks {
        @WrapOperation(method="validateStrict",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemStack;getMaxStackSize()I"))
        private static int gv2$legacyStack(ItemStack stack,Operation<Integer> original){
            return NexusArtifacts.legacyOverstack(stack)?64:original.call(stack);
        }
        @WrapOperation(method="validateContainedItemSizes",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemInstance;getMaxStackSize()I"))
        private static int gv2$legacyContents(ItemInstance stack,Operation<Integer> original){
            return NexusArtifacts.legacyOverstack(stack)?64:original.call(stack);
        }
    }
    @Mixin(BundleContents.class)
    public static abstract class SavedBundles {
        @WrapOperation(method="getWeight",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemInstance;getMaxStackSize()I"))
        private static int gv2$legacyWeight(ItemInstance stack,Operation<Integer> original){
            return NexusArtifacts.legacyOverstack(stack)?64:original.call(stack);
        }
    }
    @Mixin(BundleContents.Mutable.class)
    public static abstract class NewBundleEntries {
        @Inject(method="tryInsert",at=@At("HEAD"),cancellable=true)
        private void gv2$unpackFirst(ItemStack stack,CallbackInfoReturnable<Integer> callback){
            if(NexusArtifacts.legacyOverstack(stack))callback.setReturnValue(0);
        }
    }
    @Mixin(net.minecraft.world.inventory.AbstractContainerMenu.class)
    public static abstract class InventoryClicks {
        @Inject(method="clicked",at=@At("RETURN"))
        private void gv2$unpack(int slot,int button,net.minecraft.world.inventory.ContainerInput input,
                net.minecraft.world.entity.player.Player player,CallbackInfo callback){
            if(player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)
                NexusArtifacts.unpackLegacyPlayerStacks(serverPlayer,((net.minecraft.world.inventory.AbstractContainerMenu)(Object)this).getCarried());
        }
    }
}
