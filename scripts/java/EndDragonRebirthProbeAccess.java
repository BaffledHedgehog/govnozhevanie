package dev.govnoshevanie2.rebirthprobe.mixin;

import net.minecraft.world.level.dimension.end.EnderDragonFight;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EnderDragonFight.class)
public interface EndDragonRebirthProbeAccess {
    @Accessor("dragonKilled") void gv2$setDragonKilled(boolean killed);
    @Accessor("needsStateScanning") void gv2$setNeedsStateScanning(boolean scanning);
    @Accessor("respawnTime") int gv2$getRespawnTime();
    @Invoker("abortRespawnSequence") void gv2$abortRespawn();
    @Invoker("createNewDragon") EnderDragon gv2$createDragon();
}
