package dev.govnoshevanie2.probe.mixin;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Player.class)
public interface AdvancedSweepProbeAccess {
    @Invoker("doSweepAttack") void gv2$sweep(Entity primary,float damage,DamageSource source,float strength);
}
