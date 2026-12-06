package dev.govnoshevanie2.katanaprobe.mixin;
import dev.govnoshevanie2.KatanaClientProbe;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ClientPacketListener.class)
abstract class KatanaClientMixin {
    @Inject(method="handleMovePlayer",at=@At("HEAD"))
    private void gv2$correction(ClientboundPlayerPositionPacket packet,CallbackInfo ci){KatanaClientProbe.correction();}
    @Inject(method="handleSystemChat",at=@At("TAIL"))
    private void gv2$hud(ClientboundSystemChatPacket packet,CallbackInfo ci){KatanaClientProbe.hud(packet.content(),packet.overlay());}
}
