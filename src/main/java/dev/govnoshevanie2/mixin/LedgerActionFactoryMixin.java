package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.LedgerOreProvenance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds old ore provenance to the matching Ledger action before it is queued for persistence. */
@Pseudo
@Mixin(targets = "com.github.quiltservertools.ledger.actionutils.ActionFactory", remap = false)
abstract class LedgerActionFactoryMixin {
    @Inject(method = "blockBreakAction(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;Ljava/lang/String;"
                    + "Lnet/minecraft/world/level/block/entity/BlockEntity;)"
                    + "Lcom/github/quiltservertools/ledger/actions/BlockBreakActionType;",
            at = @At("RETURN"), require = 0, remap = false)
    private void govnoshevanie2$captureOreProvenance(Level level, BlockPos pos, BlockState oldState,
                                                      String source, BlockEntity blockEntity,
                                                      CallbackInfoReturnable<?> callback) {
        LedgerOreProvenance.capture(level, pos, oldState, callback.getReturnValue());
    }

}
