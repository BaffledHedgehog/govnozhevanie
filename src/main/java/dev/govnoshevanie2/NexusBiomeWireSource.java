package dev.govnoshevanie2;

import net.minecraft.core.RegistryAccess;

/** Registry snapshot used when a shared chunk packet's opaque biome bytes were constructed. */
public interface NexusBiomeWireSource {
    RegistryAccess nexus$sourceRegistries();
    int nexus$sectionCount();
}
