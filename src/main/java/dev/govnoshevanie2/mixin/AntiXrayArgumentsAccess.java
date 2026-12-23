package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Optional AntiXray scope keys; detached palettes must never edit an enclosing chunk packet's metadata. */
@Pseudo
@Mixin(targets = "me.drex.antixray.common.util.Arguments", remap = false)
public interface AntiXrayArgumentsAccess {
    @Accessor(value = "PACKET_INFO", remap = false)
    static ScopedValue<Object> nexus$packetInfo() { throw new AssertionError(); }

    @Accessor(value = "CHUNK_SECTION_INDEX", remap = false)
    static ScopedValue<Integer> nexus$sectionIndex() { throw new AssertionError(); }
}
