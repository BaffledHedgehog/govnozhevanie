package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.NexusClientRegistrySync;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ServerCommonPacketListenerImpl.class)
abstract class NexusRegistrySendMixin {
    @WrapMethod(method="send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V")
    private void nexus$recipientRegistries(Packet<?> packet, ChannelFutureListener listener, Operation<Void> original) {
        if ((Object) this instanceof ServerGamePacketListenerImpl game) {
            packet = NexusClientRegistrySync.outbound(game, packet);
            if (packet == null) return;
        }
        original.call(packet, listener);
    }
}
