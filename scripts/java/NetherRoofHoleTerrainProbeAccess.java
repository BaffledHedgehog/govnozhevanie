package dev.govnoshevanie2.terrainprobe.mixin;

import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "dev.govnoshevanie2.NetherRoofHoles")
public interface NetherRoofHoleTerrainProbeAccess {
    @Accessor("PROCESSED")
    static AttachmentType<Boolean> gv2$getProcessed() { throw new AssertionError(); }
}
