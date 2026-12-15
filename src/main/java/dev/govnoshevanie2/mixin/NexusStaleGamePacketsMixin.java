package dev.govnoshevanie2.mixin;

import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundStartConfigurationPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Old inventory listeners can still flush after native switchToConfig removed their player.
 * Those play packets cannot be encoded in CONFIGURATION. The replacement player resends
 * a complete inventory/world state when the native configuration handshake finishes. */
@Mixin(ServerCommonPacketListenerImpl.class)
abstract class NexusStaleGamePacketsMixin {
    @Inject(method="send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",at=@At("HEAD"),cancellable=true)
    private void nexus$dropObsoletePlayPackets(Packet<?> packet,ChannelFutureListener listener,CallbackInfo ci){
        if((Object)this instanceof NexusGameConnectionAccess game&&game.nexus$waitingForConfiguration()
                &&!(packet instanceof ClientboundStartConfigurationPacket))ci.cancel();
    }
}
