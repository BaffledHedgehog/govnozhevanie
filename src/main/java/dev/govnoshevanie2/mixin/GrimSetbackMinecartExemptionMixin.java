package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.MinecartGrimExemption;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Prevents Grim-generated resyncs while mounted, but leaves its pending teleport acknowledgement gate intact. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.manager.SetbackTeleportUtil", remap = false)
abstract class GrimSetbackMinecartExemptionMixin {
    @WrapOperation(method = {
            "executeForceResync()V", "executeNonSimulatingForceResync()V", "executeNonSimulatingSetback()V",
            "isExempt()Z", "insideUnloadedChunk()Z"
    }, at = @At(value = "FIELD", target = "Lac/grim/grimac/player/GrimPlayer;disableGrim:Z",
            opcode = Opcodes.GETFIELD), remap = false)
    private boolean govnoshevanie2$minecartSetback(@Coerce Object player, Operation<Boolean> original) {
        return MinecartGrimExemption.exempts(player) || original.call(player);
    }
}
