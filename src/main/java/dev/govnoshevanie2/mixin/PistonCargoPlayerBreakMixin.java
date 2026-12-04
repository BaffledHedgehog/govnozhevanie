package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.PistonCargo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Read the real arriving block before native playerWillDestroy/playerDestroy callbacks. */
@Mixin(ServerPlayerGameMode.class)
abstract class PistonCargoPlayerBreakMixin {
    @Shadow protected ServerLevel level;
    @Inject(method="destroyBlock",at=@At("HEAD"))
    private void gv2$settleBeforePlayerBreak(BlockPos pos,CallbackInfoReturnable<Boolean> cir){
        if(level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving
                && ((PistonCargo)moving).gv2$cargo()!=null)moving.finalTick();
    }
}
