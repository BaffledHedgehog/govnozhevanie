package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.LocalRedirect;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class LocalRedirectMixin {
    @Inject(method = "startConfiguration", at = @At("HEAD"), cancellable = true)
    private void gv2$transferBeforePacks(CallbackInfo callback) {
        if (LocalRedirect.transfer((ServerConfigurationPacketListenerImpl) (Object) this)) callback.cancel();
    }
}
