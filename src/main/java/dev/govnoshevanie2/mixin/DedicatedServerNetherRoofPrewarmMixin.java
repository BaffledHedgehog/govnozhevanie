package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NetherRoofStartupPrewarm;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Completes the persisted Nether roof pass after levels load and before initServer returns. */
@Mixin(DedicatedServer.class)
abstract class DedicatedServerNetherRoofPrewarmMixin {
    @Inject(method = "initServer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/dedicated/DedicatedServer;loadLevel()V", shift = At.Shift.AFTER))
    private void gv2$finishNetherRoofPrewarm(CallbackInfoReturnable<Boolean> cir) {
        NetherRoofStartupPrewarm.finishBeforePlayers((MinecraftServer) (Object) this);
    }
}
