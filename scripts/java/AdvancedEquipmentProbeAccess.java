package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface AdvancedEquipmentProbeAccess {
    @Invoker("detectEquipmentUpdates") void gv2$equipmentTick();
}
