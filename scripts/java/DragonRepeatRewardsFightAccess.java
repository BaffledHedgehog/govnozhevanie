package dev.govnoshevanie2.dragonprobe.mixin;

import net.minecraft.world.level.dimension.end.EnderDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.UUID;

@Mixin(EnderDragonFight.class)
public interface DragonRepeatRewardsFightAccess {
    @Accessor("dragonUUID")
    void gv2$setDragonUUID(UUID dragonUUID);
}
