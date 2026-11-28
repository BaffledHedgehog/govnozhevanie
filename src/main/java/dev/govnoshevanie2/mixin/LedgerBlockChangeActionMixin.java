package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.LedgerOreProvenance;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reapplies persisted ore provenance after Ledger restores the old block state. */
@Pseudo
@Mixin(targets = "com.github.quiltservertools.ledger.actions.BlockChangeActionType", remap = false)
abstract class LedgerBlockChangeActionMixin {
    @Inject(method = "rollback(Lnet/minecraft/server/MinecraftServer;)Z", at = @At("RETURN"),
            require = 0, remap = false)
    private void govnoshevanie2$restoreOreProvenance(MinecraftServer server,
                                                      CallbackInfoReturnable<Boolean> callback) {
        LedgerOreProvenance.restoreAfterRollback(server, this, Boolean.TRUE.equals(callback.getReturnValue()));
    }
}
