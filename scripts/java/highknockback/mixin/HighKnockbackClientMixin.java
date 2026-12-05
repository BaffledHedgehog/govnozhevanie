package dev.govnoshevanie2.highknockback.mixin;
import dev.govnoshevanie2.HighKnockbackClientProbe;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;import org.spongepowered.asm.mixin.injection.At;import org.spongepowered.asm.mixin.injection.Inject;import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ClientPacketListener.class) abstract class HighKnockbackClientMixin {
 @Inject(method="handleSetEntityMotion",at=@At("TAIL")) private void gv2$motion(ClientboundSetEntityMotionPacket packet,CallbackInfo ci){HighKnockbackClientProbe.motion(packet.id(),packet.movement());}
 @Inject(method="handleMovePlayer",at=@At("HEAD")) private void gv2$correction(ClientboundPlayerPositionPacket packet,CallbackInfo ci){HighKnockbackClientProbe.correction();}
}
