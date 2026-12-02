package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Accesses Grim's native teleport marker without linking optional Grim classes at compile time. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.utils.anticheat.update.PositionUpdate", remap = false)
interface GrimPositionUpdateAccess {
    @Invoker("isTeleport")
    boolean govnoshevanie2$isTeleport();
}
