package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhaseleonZombie;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class EntityNameMixin {
    @Inject(method = "getTypeName", at = @At("HEAD"), cancellable = true)
    private void phaseleonTypeName(CallbackInfoReturnable<Component> result) {
        // No custom name is assigned: ordinary zombie despawning still works normally.
        if (PhaseleonZombie.isPhase((Entity)(Object)this)) {
            result.setReturnValue(Component.translatable("entity.govnoshevanie2.phaseleon_zombie"));
        }
        if (dev.govnoshevanie2.ResonantCreeper.isResonant((Entity)(Object)this))
            result.setReturnValue(Component.translatable("entity.govnoshevanie2.resonant_creeper"));
        if (dev.govnoshevanie2.CrimsonWitherSkeleton.isCrimson((Entity)(Object)this))
            result.setReturnValue(Component.translatable("entity.govnoshevanie2.crimson_wither_skeleton"));
        if (dev.govnoshevanie2.Ronin.isRonin((Entity)(Object)this))
            result.setReturnValue(Component.translatable("entity.govnoshevanie2.ronin"));
    }
}
