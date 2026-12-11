package dev.govnoshevanie2.mixin;

import net.minecraft.world.level.dimension.end.EnderDragonFight;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.dimension.end.DragonRespawnStage;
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

    @Accessor("respawnStage")
    DragonRespawnStage gv2$getRespawnStage();

    @Invoker("isArenaLoaded")
    boolean gv2$isArenaLoaded();

    @Invoker("spawnExitPortal")
    void gv2$spawnExitPortal(boolean active);
}
