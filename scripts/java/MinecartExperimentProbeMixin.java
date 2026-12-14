package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Enables the main server's movement mode without editing the test world's packs. */
@Mixin(AbstractMinecart.class)
abstract class MinecartExperimentProbeMixin {
    @Inject(method="useExperimentalMovement",at=@At("HEAD"),cancellable=true)
    private static void gv2$experimental(Level level, CallbackInfoReturnable<Boolean> callback) {
        callback.setReturnValue(true);
    }
}
