package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.LocalRedirect;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class LocalRedirectMixin {
    // Wrap the transformed method: Fabric's cancellable HEAD handshake must run after us.
    @WrapMethod(method = "startConfiguration")
    private void gv2$transferBeforePacks(Operation<Void> original) {
        if (!LocalRedirect.transfer((ServerConfigurationPacketListenerImpl) (Object) this)) original.call();
    }
}
