package dev.govnoshevanie2.coppershockprobe.mixin;

import net.minecraft.world.level.saveddata.SavedDataType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "dev.govnoshevanie2.MapSurfaceBackfill")
public interface MapSurfaceBackfillTypeAccessor {
    @Accessor("TYPE")
    static SavedDataType<?> gv2$getType() { throw new AssertionError(); }
}
