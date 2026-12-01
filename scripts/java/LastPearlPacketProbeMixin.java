package dev.govnoshevanie2.pearlprobe.mixin;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class LastPearlPacketProbeMixin {
 @Shadow public ServerPlayer player;
 @Inject(method="handlePlayerAction",at=@At("HEAD"))
 private void traceDrop(ServerboundPlayerActionPacket p,CallbackInfo ci){if(player.getGameProfile().name().equals("GV2PearlTest"))System.out.println("PEARL_PACKET action="+p.getAction()+" held="+player.getMainHandItem()+" gt="+player.level().getGameTime()+" latency="+player.connection.latency());}
 @Inject(method="handleUseItem",at=@At("HEAD"))
 private void traceUse(ServerboundUseItemPacket p,CallbackInfo ci){if(player.getGameProfile().name().equals("GV2PearlTest"))System.out.println("PEARL_PACKET use held="+player.getMainHandItem()+" gt="+player.level().getGameTime());}
}
