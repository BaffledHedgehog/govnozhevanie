package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ElapsedMachine;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntity.class)
public abstract class MachineStateClockMixin {
    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void govnoshevanie2$beforeBlockStateChange(BlockState state, CallbackInfo ci) {
        if ((Object)this instanceof ElapsedMachine machine) machine.catchUpBeforeInteraction();
    }
}
