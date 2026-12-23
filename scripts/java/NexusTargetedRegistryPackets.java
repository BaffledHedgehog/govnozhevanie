package dev.govnoshevanie2.registryprobe.mixin;
import dev.govnoshevanie2.registryprobe.NexusTargetedRegistryClient;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ClientPacketListener.class)
abstract class NexusTargetedRegistryPackets {
    @Inject(method="handleSystemChat",at=@At("TAIL")) private void chat(ClientboundSystemChatPacket packet,CallbackInfo callback){var text=packet.content().getString();if(text.equals("gv2-registry-chat-before"))NexusTargetedRegistryClient.chatBefore++;if(text.equals("gv2-registry-chat-after"))NexusTargetedRegistryClient.chatAfter++;}
    @Inject(method="handleConfigurationStart",at=@At("TAIL")) private void config(ClientboundStartConfigurationPacket packet,CallbackInfo callback){NexusTargetedRegistryClient.configurations++;}
    @Inject(method="handleRespawn",at=@At("TAIL")) private void respawn(ClientboundRespawnPacket packet,CallbackInfo callback){NexusTargetedRegistryClient.respawns++;}
    @Inject(method="handleSetChunkCacheCenter",at=@At("TAIL")) private void center(ClientboundSetChunkCacheCenterPacket packet,CallbackInfo callback){NexusTargetedRegistryClient.centers++;}
    @Inject(method="handleForgetLevelChunk",at=@At("TAIL")) private void forget(ClientboundForgetLevelChunkPacket packet,CallbackInfo callback){if(packet.pos().x()==NexusTargetedRegistryClient.watchX&&packet.pos().z()==NexusTargetedRegistryClient.watchZ)NexusTargetedRegistryClient.forgotWatched++;}
}
