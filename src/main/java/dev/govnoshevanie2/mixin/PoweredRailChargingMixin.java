package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.RailwayCharging;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PoweredRailBlock.class)
abstract class PoweredRailChargingMixin {
    @Inject(method = "updateState", at = @At("HEAD"), cancellable = true)
    private void gv2$keepCharged(BlockState state, Level level, BlockPos pos, Block source, CallbackInfo info) {
        if (!RailwayCharging.charged(level, pos)) return;
        if (!state.getValue(PoweredRailBlock.POWERED))
            level.setBlock(pos, state.setValue(PoweredRailBlock.POWERED, true), Block.UPDATE_CLIENTS);
        info.cancel();
    }
}
