package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhantomMining;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class PhantomMiningInputMixin {
    @Shadow public ServerPlayer player;
    @Inject(method="handlePunch",at=@At("TAIL"))
    private void gv2$phantomPunch(ServerboundPunchPacket packet,CallbackInfo info){PhantomMining.punch(player);}
    @Inject(method="handlePlayerAction",at=@At(value="INVOKE",target="Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",shift=At.Shift.AFTER),cancellable=true)
    private void gv2$phantomBreak(ServerboundPlayerActionPacket packet,CallbackInfo info){if(PhantomMining.action(player,packet))info.cancel();}
}
