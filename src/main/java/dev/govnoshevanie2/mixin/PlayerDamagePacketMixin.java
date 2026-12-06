package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhaseEffects;
import dev.govnoshevanie2.TelescopeVision;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.damagesource.DamageTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shared recipient projection point for telescope visuals and selected silent phase hits. */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class PlayerDamagePacketMixin {
    @ModifyVariable(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",
            at = @At("HEAD"), argsOnly = true)
    private Packet<?> govnoshevanie2$viewer(Packet<?> packet) {
        if ((Object)this instanceof ServerGamePacketListenerImpl listener)
            dev.govnoshevanie2.KatanaDash.beforeSend(listener.player, packet);
        return (Object)this instanceof ServerGamePacketListenerImpl listener
                ? TelescopeVision.beforeSend(listener.player, packet) : packet;
    }
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$specialHit(Packet<?> packet, ChannelFutureListener completion, CallbackInfo ci) {
        if (completion == null && packet instanceof ClientboundDamageEventPacket damage
                && (Object)this instanceof ServerGamePacketListenerImpl listener
                && damage.entityId() == listener.player.getId() && damage.sourceType().is(DamageTypes.MOB_ATTACK)
                && PhaseEffects.isSilentAttack(listener.player)) ci.cancel();
    }
}
