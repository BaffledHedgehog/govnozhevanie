package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.GrimPlayerDimensionState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

import java.util.UUID;

@Pseudo
@Mixin(targets = "ac.grim.grimac.player.GrimPlayer", remap = false)
abstract class GrimPlayerIdentityMixin implements GrimPlayerDimensionState.GrimPlayerIdentity {
    @Shadow @Final public UUID uuid;

    @Override public UUID govnoshevanie2$uuid() { return uuid; }
}
