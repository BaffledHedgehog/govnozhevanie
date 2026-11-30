package dev.govnoshevanie2.mixin;

import net.minecraft.world.level.dimension.end.EnderDragonFight;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EnderDragonFight.class)
public interface EnderDragonFightAccessor {
    @Accessor("dragonKilled")
    boolean gv2$isDragonKilled();

    @Accessor("exitPortalLocation")
    BlockPos gv2$getExitPortalLocation();

    @Accessor("needsStateScanning")
    boolean gv2$needsStateScanning();

    @Invoker("spawnExitPortal")
    void gv2$spawnExitPortal(boolean active);
}
