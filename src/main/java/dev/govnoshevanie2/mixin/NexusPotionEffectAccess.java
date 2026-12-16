package dev.govnoshevanie2.mixin;

import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Preview only: hidden chains remain intact in Polymer's original stack payload. */
@Mixin(MobEffectInstance.class)
public interface NexusPotionEffectAccess {
    @Accessor("hiddenEffect") MobEffectInstance gv2$hiddenEffect();
}
