package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.PhantomMining;
import dev.govnoshevanie2.PhantomInputTrace;

import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Probe-only observation; the production PhantomMining class stays unchanged. */
@Mixin(PhantomMining.class)
abstract class PhantomInputTraceMixin {
    @Inject(method="punch(Lnet/minecraft/server/level/ServerPlayer;)V", at=@At("RETURN"))
    private static void gv2$tracePunch(ServerPlayer player, CallbackInfo callback) {
        PhantomInputTrace.punch(player);
    }

    @Inject(method="action(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket;)Z",
            at=@At("RETURN"))
    private static void gv2$traceAction(ServerPlayer player, ServerboundPlayerActionPacket packet,
                                        CallbackInfoReturnable<Boolean> callback) {
        PhantomInputTrace.action(player, packet.getAction().name(), packet.getPos());
    }

    @Inject(method="tick(Lnet/minecraft/server/level/ServerPlayer;)V", at=@At("RETURN"))
    private static void gv2$traceTick(ServerPlayer player, CallbackInfo callback) {
        PhantomInputTrace.tick(player);
    }
}
