package dev.govnoshevanie2.frameprobe.mixin;

import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ExperienceOrb.class)
public interface FurnaceFrameExperienceCountAccess {
    @Accessor("count")
    int gv2$getCount();
}
