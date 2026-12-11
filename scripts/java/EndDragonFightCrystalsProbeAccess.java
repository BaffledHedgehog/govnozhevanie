package dev.govnoshevanie2.endprobe.mixin;

import net.minecraft.world.level.dimension.end.EnderDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(EnderDragonFight.class)
public interface EndDragonFightCrystalsProbeAccess {
    @Accessor("aliveCrystals")
    void gv2$setCrystalsAlive(int count);
}
