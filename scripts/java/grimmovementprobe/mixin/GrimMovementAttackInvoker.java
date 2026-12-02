package dev.govnoshevanie2.grimmovementprobe.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Probe-only bridge to vanilla's normal client attack routine. */
@Mixin(Minecraft.class)
public interface GrimMovementAttackInvoker {
    @Invoker("startAttack")
    boolean gv2$invokeStartAttack();
}
