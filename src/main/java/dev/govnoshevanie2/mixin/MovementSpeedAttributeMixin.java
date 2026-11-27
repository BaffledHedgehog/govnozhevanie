package dev.govnoshevanie2.mixin;

import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import com.llamalad7.mixinextras.sugar.Local;

@Mixin(RangedAttribute.class)
public abstract class MovementSpeedAttributeMixin {
    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, index = 6)
    private static double govnoshevanie2$unboundMovementSpeed(double maxValue, @Local(argsOnly = true) String descriptionId) {
        return descriptionId.equals("attribute.name.movement_speed") ? Double.MAX_VALUE : maxValue;
    }
}
