package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.*;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import java.util.Map;

/** Relax only procedural bonuses and high native effect bonuses. */
@Mixin(AttributeInstance.class)
abstract class NexusArtifactAttributeMixin {
    @Shadow @Final private Map<Identifier, AttributeModifier> modifierById;

    @WrapOperation(method = "calculateValue", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/attributes/Attribute;sanitizeValue(D)D"))
    private double gv2$allowGeneratedUpperRange(Attribute attribute, double value, Operation<Double> original) {
        if (!(attribute instanceof RangedAttribute ranged) || Double.isNaN(value)) return original.call(attribute, value);
        boolean generated = false;
        for (var modifier : modifierById.values()) {
            var id = modifier.id();
            if (id.getNamespace().equals("govnoshevanie2")
                    && (id.getPath().startsWith("artifact/") || id.getPath().startsWith("ability/"))) {
                generated = true; break;
            }
            if (id.getNamespace().equals("minecraft") && id.getPath().startsWith("effect.")
                    && modifier.amount() > ranged.getMaxValue()) {
                generated = true; break;
            }
        }
        double representationMax = attribute == Attributes.MAX_HEALTH.value() || attribute == Attributes.SCALE.value()
                || attribute == Attributes.MAX_ABSORPTION.value() ? Float.MAX_VALUE : Double.MAX_VALUE;
        return generated ? Math.max(ranged.getMinValue(), Math.min(representationMax, value))
                : original.call(attribute, value);
    }
}
