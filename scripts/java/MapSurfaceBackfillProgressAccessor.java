package dev.govnoshevanie2.coppershockprobe.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

@Mixin(targets = "dev.govnoshevanie2.MapSurfaceBackfill$Progress")
public interface MapSurfaceBackfillProgressAccessor {
    @Accessor("version") int gv2$getVersion();
    @Accessor("version") void gv2$setVersion(int value);
    @Accessor("regions") List<String> gv2$getRegions();
    @Accessor("region") int gv2$getRegion();
    @Accessor("region") void gv2$setRegion(int value);
    @Accessor("chunk") int gv2$getChunk();
    @Accessor("chunk") void gv2$setChunk(int value);
    @Accessor("complete") boolean gv2$isComplete();
    @Accessor("complete") void gv2$setComplete(boolean value);
    @Invoker("saveProgress") void gv2$markDirty();
}
