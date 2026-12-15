package dev.govnoshevanie2.mixin;

import net.minecraft.network.protocol.game.ServerboundConfigurationAcknowledgedPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Native 26.3 installs the configuration listener on acknowledgment but only the
 * login path starts its tasks. Runtime registry synchronization must start them too. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class NexusReconfigurationMixin {
    @Inject(method="handleConfigurationAcknowledged",at=@At("TAIL"))
    private void nexus$startTasks(ServerboundConfigurationAcknowledgedPacket packet,CallbackInfo ci){
        var access=(NexusCommonAccess)this;
        if(access.nexus$connection().getPacketListener() instanceof ServerConfigurationPacketListenerImpl configuration)
            access.nexus$server().execute(configuration::startConfiguration);
    }
}
