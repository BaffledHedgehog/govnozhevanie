package dev.govnoshevanie2.dragonprobe.mixin;

import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ExperienceOrb.class)
public interface DragonRepeatRewardsCountAccess {
    @Accessor("count")
    int gv2$getCount();
}
