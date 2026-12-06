package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.WorldDecay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Natural retro-generation must not enqueue hundreds of thousands of artificial player actions. */
@Pseudo
@Mixin(targets="com.github.quiltservertools.ledger.listeners.BlockEventListenerKt",remap=false)
abstract class WorldDecayLedgerMixin {
    @Inject(method="onBlockChange",at=@At("HEAD"),cancellable=true,remap=false)
    private static void gv2$naturalMigration(CallbackInfo ci){if(WorldDecay.MIGRATING.isBound() && WorldDecay.MIGRATING.get())ci.cancel();}
}
