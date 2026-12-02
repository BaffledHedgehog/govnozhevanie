package dev.govnoshevanie2.sweepprobe.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LivingEntity.class)
public interface SweepAttackProbeTickerAccess {
    @Accessor("attackStrengthTicker") int gv2$getAttackStrengthTicker();
    @Accessor("attackStrengthTicker") void gv2$setAttackStrengthTicker(int value);
}
