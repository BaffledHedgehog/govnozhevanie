package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.ArtifactRecipe;
import dev.govnoshevanie2.ArtifactRecipePlacement;
import dev.govnoshevanie2.NexusArtifacts;
import net.minecraft.core.Holder;
import net.minecraft.recipebook.ServerPlaceRecipe;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.StackedItemContents;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.List;

/** Native placement uses item holders, so scope component matching to this one recipe. */
public final class ArtifactRecipeBookMixins {
    @Mixin(ServerPlaceRecipe.class)
    public static abstract class Placement {
        @WrapMethod(method="placeRecipe(Lnet/minecraft/recipebook/ServerPlaceRecipe$CraftingMenuAccess;IILjava/util/List;Ljava/util/List;Lnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/item/crafting/RecipeHolder;ZZ)Lnet/minecraft/world/inventory/RecipeBookMenu$PostPlaceAction;")
        private static <I extends RecipeInput,R extends Recipe<I>> RecipeBookMenu.PostPlaceAction gv2$markerPlacement(
                ServerPlaceRecipe.CraftingMenuAccess<R> menu,int width,int height,List<Slot> grid,List<Slot> clear,
                Inventory inventory,RecipeHolder<R> holder,boolean maximum,boolean bypass,Operation<RecipeBookMenu.PostPlaceAction> original) {
            Boolean previous = ArtifactRecipePlacement.ACTIVE.get();
            if (holder.value() instanceof ArtifactRecipe) ArtifactRecipePlacement.ACTIVE.set(true); else ArtifactRecipePlacement.ACTIVE.remove();
            try { return original.call(menu,width,height,grid,clear,inventory,holder,maximum,bypass); }
            finally { if (previous == null) ArtifactRecipePlacement.ACTIVE.remove(); else ArtifactRecipePlacement.ACTIVE.set(previous); }
        }
    }
    @Mixin(StackedItemContents.class)
    public static abstract class Contents {
        @Inject(method="accountSimpleStack",at=@At("HEAD"),cancellable=true)
        private void gv2$includeMarkedEquipment(ItemStack stack,CallbackInfo ci) {
            if (!ArtifactRecipePlacement.active()) return;
            if (NexusArtifacts.isArtifact(stack)) ((StackedItemContents)(Object)this).accountStack(stack);
            ci.cancel();
        }
        @Inject(method="accountStack(Lnet/minecraft/world/item/ItemStack;I)V",at=@At("HEAD"),cancellable=true)
        private void gv2$onlyMarkedIngredients(ItemStack stack,int count,CallbackInfo ci) {
            if (ArtifactRecipePlacement.active() && !NexusArtifacts.isArtifact(stack)) ci.cancel();
        }
    }
    @Mixin(Inventory.class)
    public static abstract class Selection {
        @Inject(method="findSlotMatchingCraftingIngredient",at=@At("HEAD"),cancellable=true)
        private void gv2$findMarkedStack(Holder<Item> item,ItemStack template,CallbackInfoReturnable<Integer> cir) {
            if (!ArtifactRecipePlacement.active()) return;
            var inventory = (Inventory)(Object)this;
            for (int i = 0; i < 36; i++) {
                ItemStack stack = inventory.getItem(i);
                if (stack.is(item) && NexusArtifacts.isArtifact(stack)
                        && (template.isEmpty() || ItemStack.isSameItemSameComponents(template,stack))) { cir.setReturnValue(i); return; }
            }
            cir.setReturnValue(-1);
        }
    }
}
