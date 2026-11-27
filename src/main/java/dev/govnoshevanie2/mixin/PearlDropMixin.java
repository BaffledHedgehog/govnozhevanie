package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhantomPearls;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class PearlDropMixin {
    @Redirect(method = "handlePlayerAction", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;drop(Z)V"))
    private void govnoshevanie2$pearlDrop(ServerPlayer player, boolean all) { PhantomPearls.drop(player, all); }
}

@Mixin(net.minecraft.server.players.PlayerList.class)
abstract class PearlDisconnectMixin {
    @org.spongepowered.asm.mixin.injection.Inject(method = "remove", at = @At("HEAD"))
    private void govnoshevanie2$flushBeforeSave(ServerPlayer player,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        PhantomPearls.disconnected(player);
    }
}
