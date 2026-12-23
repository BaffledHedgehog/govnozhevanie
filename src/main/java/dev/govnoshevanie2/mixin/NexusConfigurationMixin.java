package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.NexusWorlds;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
@Mixin(ServerConfigurationPacketListenerImpl.class)
public abstract class NexusConfigurationMixin {
    @Inject(method="startConfiguration",at=@At("HEAD"))
    private void nexus$version(CallbackInfo ci){var self=(ServerConfigurationPacketListenerImpl)(Object)this;NexusWorlds.configuration(((NexusCommonAccess)this).nexus$server(),self.getOwner().id());}
    @ModifyExpressionValue(method="startConfiguration",at=@At(value="INVOKE",target="Lnet/minecraft/server/MinecraftServer;registries()Lnet/minecraft/core/LayeredRegistryAccess;"))
    private net.minecraft.core.LayeredRegistryAccess<net.minecraft.server.RegistryLayer> nexus$actualSnapshot(net.minecraft.core.LayeredRegistryAccess<net.minecraft.server.RegistryLayer> layers){
        var self=(ServerConfigurationPacketListenerImpl)(Object)this;
        var snapshot=layers.compositeAccess();
        NexusWorlds.configurationSnapshot(((NexusCommonAccess)this).nexus$server(),self.getOwner().id(),snapshot);
        var context=((net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider)this).getPacketContext();
        @SuppressWarnings("unchecked") var key=(net.fabricmc.fabric.api.networking.v1.context.PacketContext.Key<net.minecraft.core.RegistryAccess>)(Object)net.fabricmc.fabric.api.networking.v1.context.PacketContext.REGISTRY_ACCESS;
        context.set(key,snapshot);
        return layers;
    }
    @Inject(method="onDisconnect",at=@At("HEAD"))
    private void nexus$disconnected(net.minecraft.network.DisconnectionDetails details,CallbackInfo ci){var self=(ServerConfigurationPacketListenerImpl)(Object)this;NexusWorlds.configurationDisconnected(((NexusCommonAccess)this).nexus$server(),self.getOwner().id());}
}
