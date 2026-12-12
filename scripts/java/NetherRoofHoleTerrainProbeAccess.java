package dev.govnoshevanie2.terrainprobe.mixin;

import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.gen.Accessor;
import net.minecraft.server.level.ServerLevel;

@Mixin(targets = "dev.govnoshevanie2.NetherRoofHoles")
public interface NetherRoofHoleTerrainProbeAccess {
    @Accessor("PROCESSED")
    static AttachmentType<Boolean> gv2$getProcessed() { throw new AssertionError(); }

    @Accessor("PROCESSED_V4")
    static AttachmentType<Boolean> gv2$getProcessedV4() { throw new AssertionError(); }

    @Invoker("processPending")
    static void gv2$processPending(ServerLevel level) { throw new AssertionError(); }
}
