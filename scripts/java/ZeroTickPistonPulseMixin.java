package dev.govnoshevanie2.zerotickmixins;

import dev.govnoshevanie2.ZeroTickPistonFixture;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PistonBaseBlock.class)
abstract class ZeroTickPistonPulseMixin {
    @Inject(method="triggerEvent",at=@At("RETURN"))
    private void pulse(BlockState state,Level level,BlockPos pos,int type,int data,CallbackInfoReturnable<Boolean> result) {
        ZeroTickPistonFixture.event(level,pos,type,result.getReturnValueZ());
    }
}
