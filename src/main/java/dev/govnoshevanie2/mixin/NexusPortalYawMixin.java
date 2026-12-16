package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusPortalView;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class NexusPortalYawMixin {
    @Shadow public ServerPlayer player;

    @Inject(method="handleMovePlayer",at=@At("TAIL"))
    private void gv2$cameraWinding(ServerboundMovePlayerPacket packet,CallbackInfo ci) {
        if(packet.hasRotation())NexusPortalView.observe(player,packet.getYRot(player.getYRot()));
    }
}
