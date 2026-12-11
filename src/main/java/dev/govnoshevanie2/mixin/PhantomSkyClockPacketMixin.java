package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhantomSkyClock;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ServerCommonPacketListenerImpl.class)
abstract class PhantomSkyClockPacketMixin {
    @ModifyVariable(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",
            at = @At("HEAD"), argsOnly = true)
    private Packet<?> gv2$phantomSolarNightClock(Packet<?> packet) {
        if (packet instanceof ClientboundSetTimePacket timePacket
                && (Object) this instanceof ServerGamePacketListenerImpl connection) {
            return PhantomSkyClock.forPlayer(connection.player, timePacket);
        }
        return packet;
    }
}
