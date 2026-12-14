package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.MinecartBehavior;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Chooses a native behavior in the fixture without changing saved feature packs. */
@Mixin(AbstractMinecart.class)
public interface MinecartProbeAccess {
    @Mutable @Accessor("behavior") void gv2$behavior(MinecartBehavior behavior);
}
