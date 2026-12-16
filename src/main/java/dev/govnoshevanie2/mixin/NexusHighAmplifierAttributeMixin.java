package dev.govnoshevanie2.mixin;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.world.effect.MobEffect$AttributeTemplate")
abstract class NexusHighAmplifierAttributeMixin {
    @Shadow @Final private Identifier id;
    @Shadow @Final private double amount;
    @Shadow @Final private AttributeModifier.Operation operation;

    @Inject(method = "create", at = @At("HEAD"), cancellable = true)
    private void gv2$avoidLevelOverflow(int amplifier, CallbackInfoReturnable<AttributeModifier> cir) {
        if (amplifier == Integer.MAX_VALUE)
            cir.setReturnValue(new AttributeModifier(id, amount * ((double) amplifier + 1), operation));
    }
}
