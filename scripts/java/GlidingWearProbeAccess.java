package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface GlidingWearProbeAccess {
    @Accessor("fallFlyTicks") void gv2$flightTicks(int ticks);
    @Invoker("updateFallFlying") void gv2$updateGliding();
}
