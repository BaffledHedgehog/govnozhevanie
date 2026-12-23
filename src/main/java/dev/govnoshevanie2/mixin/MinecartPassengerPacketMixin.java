package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MinecartPassengerSync;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundMoveMinecartPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ServerCommonPacketListenerImpl.class)
abstract class MinecartPassengerPacketMixin {
    @ModifyVariable(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",
            at = @At("HEAD"), argsOnly = true)
    private Packet<?> gv2$keepFastRiderInStreamedChunks(Packet<?> packet) {
        return packet instanceof ClientboundMoveMinecartPacket movement
                && (Object)this instanceof ServerGamePacketListenerImpl connection
                ? MinecartPassengerSync.forPlayer(connection.player, movement) : packet;
    }
}
