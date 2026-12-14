package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Prepare a native deep sleeper without waiting 100 idle test ticks. */
@Mixin(Player.class)
public interface SolarSleepProbeAccess {
    @Accessor("sleepCounter") void gv2$deepSleepTicks(int ticks);
}
