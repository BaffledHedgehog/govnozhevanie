package dev.govnoshevanie2;

import net.fabricmc.fabric.impl.networking.UntrackedPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.util.ArrayList;
import java.util.List;

/** Record the native packets a console-only probe actor would receive. */
final class ProbePackets extends ServerGamePacketListenerImpl implements UntrackedPacketListener {
    final List<Packet<?>> sent = new ArrayList<>();
    ProbePackets(ServerPlayer actor) {
        super(actor.level().getServer(), new Connection(PacketFlow.SERVERBOUND), actor,
                CommonListenerCookie.createInitial(actor.getGameProfile(), false));
        actor.connection = this;
    }
    @Override public void send(Packet<?> packet) { sent.add(packet); }
    @Override public void send(Packet<?> packet, io.netty.channel.ChannelFutureListener listener) { sent.add(packet); }
    @Override public boolean isAcceptingMessages() { return true; }
}
