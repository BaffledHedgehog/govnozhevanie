package dev.govnoshevanie2.sensorprobe.mixin;

import dev.govnoshevanie2.NetherRoofHoles;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(NetherRoofHoles.class)
public interface NetherRoofSensorProbeAccess {
    @Accessor("PROCESSED")
    static AttachmentType<Boolean> gv2$getProcessed() { throw new AssertionError(); }
}
