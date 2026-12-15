package dev.govnoshevanie2.mixin;

import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Refreshes Fabric's per-connection registry view before a Nexus registry reconfiguration. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class NexusPacketContextRegistryMixin {
    @Inject(method = "switchToConfig", at = @At("HEAD"))
    private void nexus$refreshRegistryContext(CallbackInfo ci) {
        PacketContext context = ((PacketContextProvider) this).getPacketContext();
        MinecraftServer server = context.get(PacketContext.SERVER_INSTANCE);
        if (server == null) return;

        @SuppressWarnings("unchecked")
        PacketContext.Key<RegistryAccess> registryAccessKey =
                (PacketContext.Key<RegistryAccess>) (Object) PacketContext.REGISTRY_ACCESS;
        context.set(registryAccessKey, server.registryAccess());
    }
}
