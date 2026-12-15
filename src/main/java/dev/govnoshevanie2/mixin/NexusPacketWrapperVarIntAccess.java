package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "com.github.retrooper.packetevents.wrapper.PacketWrapper", remap = false)
public interface NexusPacketWrapperVarIntAccess {
    @Invoker(value = "readVarInt", remap = false)
    int nexus$readVarInt();
}
