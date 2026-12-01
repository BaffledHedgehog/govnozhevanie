package dev.govnoshevanie2.furnaceprobe.mixin;

import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Probe-only view of the native fuel timer, without reflection. */
@Mixin(MinecartFurnace.class)
public interface FurnaceMinecartProbeFuelAccess {
    @Accessor("fuel") int gv2$getFuelTicks();
}
