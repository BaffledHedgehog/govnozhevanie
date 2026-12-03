package dev.govnoshevanie2.probe.mixin;

import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Console-only fixture: hold the unrelated vanilla latency estimate at 20 ms. */
@Mixin(ServerCommonPacketListenerImpl.class)
public interface LatencyProbeAccess {
    @Accessor("latency") void gv2$setVanillaLatency(int latency);
}
