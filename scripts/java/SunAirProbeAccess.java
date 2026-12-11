package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Probe access to the native undead sunlight path, without reflection. */
@Mixin(Mob.class)
public interface SunAirProbeAccess {
    @Invoker("isSunBurnTick") boolean gv2$callSunBurn();
    @Invoker("burnUndead") void gv2$burnUndead();
}
