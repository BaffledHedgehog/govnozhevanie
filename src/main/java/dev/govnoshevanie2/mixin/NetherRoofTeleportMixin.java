package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NetherRoofAccess;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class NetherRoofTeleportMixin {
    @Shadow public ServerPlayer player;
    @Inject(method="teleport(Lnet/minecraft/world/entity/PositionMoveRotation;Ljava/util/Set;)V",at=@At("HEAD"))
    private void gv2$discontinuousRoofMovement(CallbackInfo ci){ NetherRoofAccess.teleported(player); }
}
