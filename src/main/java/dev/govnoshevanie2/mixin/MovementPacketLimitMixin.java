package dev.govnoshevanie2.mixin;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Removes the fixed squared-displacement threshold used by vanilla moved-too-quickly checks. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class MovementPacketLimitMixin {
    @ModifyConstant(method = "handlePlayerPositionChange", constant = @org.spongepowered.asm.mixin.injection.Constant(floatValue = 100.0F))
    private float govnoshevanie2$removeMovedTooQuicklyLimit(float limit) {
        return Float.MAX_VALUE;
    }

    @ModifyConstant(method = "handlePlayerPositionChange", constant = @org.spongepowered.asm.mixin.injection.Constant(floatValue = 300.0F))
    private float govnoshevanie2$removeFlyingMovedTooQuicklyLimit(float limit) {
        return Float.MAX_VALUE;
    }

    @ModifyConstant(method = "handleMoveVehicle", constant = @org.spongepowered.asm.mixin.injection.Constant(doubleValue = 100.0))
    private double govnoshevanie2$removeVehicleMovedTooQuicklyLimit(double limit) {
        return Double.MAX_VALUE;
    }
}
