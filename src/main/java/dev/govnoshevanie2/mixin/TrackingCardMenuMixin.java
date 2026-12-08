package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.SurveillanceCameras;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Remove revoked storage items before the first full menu snapshot reaches the client. */
@Mixin(ServerPlayer.class)
abstract class TrackingCardMenuMixin {
    @Inject(method = "initMenu", at = @At("HEAD"))
    private void gv2PruneBeforePublication(AbstractContainerMenu menu, CallbackInfo callback) {
        var player = (ServerPlayer)(Object)this;
        SurveillanceCameras.pruneMenu(menu, player.level().getServer());
    }
}
