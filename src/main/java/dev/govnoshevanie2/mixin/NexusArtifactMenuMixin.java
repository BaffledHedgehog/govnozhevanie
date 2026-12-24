package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusArtifacts;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Refresh old generated rewards before the opened menu is sent to the client. */
@Mixin(ServerPlayer.class)
abstract class NexusArtifactMenuMixin {
    @Inject(method = "initMenu", at = @At("HEAD"))
    private void gv2RefreshArtifacts(AbstractContainerMenu menu, CallbackInfo callback) {
        var player = (ServerPlayer)(Object)this;
        if (player.isSpectator()) return;
        var server = player.level().getServer();
        NexusArtifacts.refreshPlayerInventory(player);
        for (var slot : menu.slots) {
            var before=slot.getItem().getComponentsPatch();
            NexusArtifacts.refreshLegacy(slot.getItem(), server);
            if(!before.equals(slot.getItem().getComponentsPatch()))slot.setChanged();
        }
    }
}
