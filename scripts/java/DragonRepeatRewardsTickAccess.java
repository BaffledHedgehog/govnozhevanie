package dev.govnoshevanie2.dragonprobe.mixin;

import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EnderDragon.class)
public interface DragonRepeatRewardsTickAccess {
    @Invoker("tickDeath")
    void gv2$tickDeath();
}
