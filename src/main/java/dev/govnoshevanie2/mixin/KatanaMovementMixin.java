package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.KatanaDash;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ServerGamePacketListenerImpl.class)
abstract class KatanaMovementMixin {
    @Shadow public ServerPlayer player;
    @Inject(method="handleMovePlayer",at=@At("TAIL"))
    private void gv2$dashContacts(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (packet.hasPosition() && player.level().getServer().isSameThread()) KatanaDash.moved(player);
    }
}
