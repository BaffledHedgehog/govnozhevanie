package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Matches Grim's piston push limit to the native resolver's 256-block limit. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.utils.data.movable.PistonStructure", remap = false)
abstract class GrimPistonStructureMixin {
    @ModifyConstant(method = "addBlockLine", constant = @Constant(intValue = 12), remap = false)
    private int govnoshevanie2$matchNativePistonPushLimit(int vanillaLimit) {
        return dev.govnoshevanie2.PistonBlockEntities.PUSH_LIMIT;
    }
}
