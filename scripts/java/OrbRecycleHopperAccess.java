package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(HopperBlockEntity.class)
public interface OrbRecycleHopperAccess {
    @Invoker("setCooldown") void gv2$setCooldown(int cooldown);
}
