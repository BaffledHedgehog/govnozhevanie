package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.ArtifactBags;
import dev.govnoshevanie2.Content;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Keep vanilla scroll selection on the owner's contents, after the packet thread check. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class ArtifactBagSelectionMixin {
    @Shadow public ServerPlayer player;
    @WrapOperation(method="handleBundleItemSelectedPacket",at=@At(value="INVOKE",target="Lnet/minecraft/world/inventory/AbstractContainerMenu;setSelectedBundleItemIndex(II)V"))
    private void gv2$select(AbstractContainerMenu menu,int slot,int selected,Operation<Void> original){
        if(slot>=0&&slot<menu.slots.size()&&menu.getSlot(slot).getItem().is(Content.ARTIFACT_BAG))ArtifactBags.select(player,slot,selected);
        else original.call(menu,slot,selected);
    }
}
