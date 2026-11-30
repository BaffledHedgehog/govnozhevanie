package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.MinecartGrimExemption;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Suppress Grim flagging and packet edits only for native minecart passengers. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.checks.Check", remap = false)
abstract class GrimCheckMinecartExemptionMixin {
    @WrapOperation(method = {"shouldModifyPackets()Z", "recordFlag(Ljava/util/function/Supplier;)Z",
            "recordFlag(Lac/grim/grimac/checks/Check$BinaryVerbose;)Z"}, at = @At(value = "FIELD",
            target = "Lac/grim/grimac/player/GrimPlayer;disableGrim:Z", opcode = Opcodes.GETFIELD), remap = false)
    private boolean govnoshevanie2$minecartFlagOrPacketGate(@Coerce Object player, Operation<Boolean> original) {
        return MinecartGrimExemption.exempts(player) || original.call(player);
    }
}
