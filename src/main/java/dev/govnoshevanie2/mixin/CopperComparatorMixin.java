package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.CopperNetworks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Contextual voltage input avoids globally changing native copper analog behavior. */
@Mixin(ComparatorBlock.class)
abstract class CopperComparatorMixin {
    @Inject(method = "getInputSignal", at = @At("HEAD"), cancellable = true)
    private void gv2$voltageInput(Level level, BlockPos pos, BlockState state,
                                 CallbackInfoReturnable<Integer> result) {
        if (!(level instanceof ServerLevel server)) return;
        var source = pos.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING));
        int output = CopperNetworks.comparatorVoltage(server, source);
        if (output >= 0) result.setReturnValue(output);
    }
}
