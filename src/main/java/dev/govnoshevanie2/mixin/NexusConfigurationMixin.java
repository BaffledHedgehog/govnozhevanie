package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.NexusWorlds;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ServerConfigurationPacketListenerImpl.class)
public abstract class NexusConfigurationMixin {
    @Inject(method="startConfiguration",at=@At("HEAD"))
    private void nexus$version(CallbackInfo ci){var self=(ServerConfigurationPacketListenerImpl)(Object)this;NexusWorlds.configuration(((NexusCommonAccess)this).nexus$server(),self.getOwner().id());}
    @Inject(method="onDisconnect",at=@At("HEAD"))
    private void nexus$disconnected(net.minecraft.network.DisconnectionDetails details,CallbackInfo ci){var self=(ServerConfigurationPacketListenerImpl)(Object)this;NexusWorlds.configurationDisconnected(((NexusCommonAccess)this).nexus$server(),self.getOwner().id());}
}
