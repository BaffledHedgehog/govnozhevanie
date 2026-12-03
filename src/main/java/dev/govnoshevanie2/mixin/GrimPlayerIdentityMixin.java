package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.GrimPlayerDimensionState;
import dev.govnoshevanie2.TabLatency;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

@Pseudo
@Mixin(targets = "ac.grim.grimac.player.GrimPlayer", remap = false)
abstract class GrimPlayerIdentityMixin implements GrimPlayerDimensionState.GrimPlayerIdentity {
    @Shadow @Final public UUID uuid;
    @Shadow public abstract int getTransactionPing();
    @Unique private final long govnoshevanie2$latencyGeneration = System.nanoTime();

    @Inject(method = "addTransactionResponse(S)Z", at = @At("RETURN"))
    private void govnoshevanie2$publishLatency(short id, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ())
            TabLatency.record(uuid, govnoshevanie2$latencyGeneration, getTransactionPing());
    }

    @Override public UUID govnoshevanie2$uuid() { return uuid; }
}
