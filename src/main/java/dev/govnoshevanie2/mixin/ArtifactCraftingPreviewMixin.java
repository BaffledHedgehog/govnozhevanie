package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.ArtifactItems;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

/** Vanilla calls Item.onCraftedBy before attempting a shift transfer, even when it fails. */
@Mixin(CraftingMenu.class)
abstract class ArtifactCraftingPreviewMixin {
    @WrapMethod(method="quickMoveStack")
    private ItemStack gv2$keepUnclaimedRollHidden(Player player,int index,Operation<ItemStack> original) {
        var menu=(CraftingMenu)(Object)this;
        ItemStack preview=index==0?menu.getSlot(0).getItem():ItemStack.EMPTY;
        boolean hidden=ArtifactItems.isCraftingPreview(preview);
        try {return original.call(player,index);}
        finally {
            if(hidden&&!preview.isEmpty()&&menu.getSlot(0).getItem()==preview)
                ArtifactItems.hideCraftingPreview(preview);
        }
    }
}
