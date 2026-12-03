package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.CopperNetworks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CrafterBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Filter copper throughout the native input query, including placement and strong-power forwarding. */
@Mixin(CrafterBlock.class)
abstract class CrafterCopperSignalMixin {
    @WrapOperation(method = {"neighborChanged", "getStateForPlacement"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;hasNeighborSignal(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean gv2$ignoreCopperPower(Level level, BlockPos pos, Operation<Boolean> original) {
        return level instanceof ServerLevel
                ? CopperNetworks.crafterSignal(() -> original.call(level, pos)) : original.call(level, pos);
    }
}
