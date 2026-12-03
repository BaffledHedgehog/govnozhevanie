package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractArrow.class)
public interface ArrowDamageProbeAccess {
    @Accessor("baseDamage") double gv2$baseDamage();
}
