package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/** Keeps Grim's piston prediction aligned with this mod's native lodestone PUSH_PULL rule. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.utils.nmsutil.PistonPushReaction", remap = false)
abstract class GrimLodestonePistonReactionMixin {
    @Shadow @Final @Mutable private static Set<?> BLOCK;

    @Inject(method = "<clinit>", at = @At("TAIL"), remap = false)
    private static void govnoshevanie2$allowPushedLodestone(CallbackInfo callback) {
        var movable = new java.util.HashSet<>(BLOCK);
        movable.removeIf(stateType -> "lodestone".equals(stateType.toString())
                || "minecraft:lodestone".equals(stateType.toString()));
        BLOCK = Set.copyOf(movable);
    }
}
