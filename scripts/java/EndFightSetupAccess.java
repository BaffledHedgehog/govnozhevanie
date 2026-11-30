package dev.govnoshevanie2.endprobe.mixin;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.*;
@Mixin(EnderDragonFight.class)
public interface EndFightSetupAccess {
    @Accessor("needsStateScanning") boolean gv2$needsStateScanning();
    @Invoker("scanState") void gv2$scanState();
    @Accessor("needsStateScanning") void gv2$setNeedsStateScanning(boolean scanning);
    @Invoker("findOrCreateDragon") void gv2$findOrCreateDragon();
}
