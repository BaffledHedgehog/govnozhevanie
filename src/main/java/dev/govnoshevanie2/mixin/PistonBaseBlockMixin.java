package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.OreOrigins;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(PistonBaseBlock.class)
abstract class PistonBaseBlockMixin {
    @Inject(method = "moveBlocks(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Z)Z",
            at = @At("HEAD"))
    private void govnoshevanie2$beginOreOriginCapture(Level level, BlockPos pos, Direction direction,
                                                       boolean extending, CallbackInfoReturnable<Boolean> cir) {
        OreOrigins.beginPistonMove(level);
        dev.govnoshevanie2.CopperNetworks.beginPiston();
    }

    @Redirect(method = "moveBlocks(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Z)Z",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/piston/PistonStructureResolver;getToPush()Ljava/util/List;"))
    private List<BlockPos> govnoshevanie2$captureOreOrigins(PistonStructureResolver resolver) {
        return OreOrigins.capturePistonSources(resolver.getToPush());
    }

    @Inject(method = "moveBlocks(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Z)Z",
            at = @At("RETURN"))
    private void govnoshevanie2$endOreOriginCapture(Level level, BlockPos pos, Direction direction,
                                                     boolean extending, CallbackInfoReturnable<Boolean> cir) {
        OreOrigins.endPistonMove();
        dev.govnoshevanie2.CopperNetworks.endPiston();
    }
}
