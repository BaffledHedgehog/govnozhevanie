package dev.govnoshevanie2.drillhardness.mixin;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import dev.govnoshevanie2.DrillProductionData;
import dev.govnoshevanie2.OreOrigins;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Probe-only attachment/data accessors used to restore test chunks byte-for-byte in meaning. */
public final class DrillHardnessAttachmentAccessors {
    private DrillHardnessAttachmentAccessors() { }

    @Mixin(OreOrigins.class)
    public interface OriginsAttachment {
        @Accessor("ATTACHMENT")
        static AttachmentType<?> gv2$getAttachment() { throw new AssertionError(); }
    }

    @Mixin(targets = "dev.govnoshevanie2.OreOrigins$Data")
    public interface OriginsData {
        @Accessor("placedPositions") it.unimi.dsi.fastutil.longs.LongOpenHashSet gv2$getPlaced();
        @Accessor("naturalPositions") it.unimi.dsi.fastutil.longs.LongOpenHashSet gv2$getNatural();
        @Accessor("revision") long gv2$getRevision();
        @Accessor("revision") void gv2$setRevision(long revision);
    }

    @Mixin(DrillProductionData.class)
    public interface ProductionAttachment {
        @Accessor("ATTACHMENT")
        static AttachmentType<?> gv2$getAttachment() { throw new AssertionError(); }
    }

    @Mixin(targets = "dev.govnoshevanie2.DrillProductionData$ChunkData")
    public interface ProductionData {
        @Accessor("patches") java.util.LinkedHashMap<?, ?> gv2$getPatches();
        @Accessor("patches") void gv2$setPatches(java.util.LinkedHashMap<?, ?> patches);
        @Accessor("machineRevision") long gv2$getMachineRevision();
        @Accessor("machineRevision") void gv2$setMachineRevision(long revision);
        @Accessor("dirty") boolean gv2$isDirty();
        @Accessor("dirty") void gv2$setDirty(boolean dirty);
    }
}
