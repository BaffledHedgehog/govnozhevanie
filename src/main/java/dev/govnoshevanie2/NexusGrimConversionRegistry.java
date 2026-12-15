package dev.govnoshevanie2;

import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;

/** Per-call native registry view used only while Grim converts a native item stack. */
public final class NexusGrimConversionRegistry {
    private static final ThreadLocal<RegistryAccess.Frozen> CURRENT = new ThreadLocal<>();

    private NexusGrimConversionRegistry() {}

    public static <T> T with(RegistryAccess.Frozen access, java.util.function.Supplier<T> operation) {
        RegistryAccess.Frozen previous = CURRENT.get();
        CURRENT.set(access);
        try {
            return operation.get();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    public static RegistryAccess.Frozen current() {
        return CURRENT.get();
    }

    public static Registry<net.minecraft.world.item.enchantment.Enchantment> enchantments(RegistryAccess access) {
        return access.lookupOrThrow(Registries.ENCHANTMENT);
    }
}
