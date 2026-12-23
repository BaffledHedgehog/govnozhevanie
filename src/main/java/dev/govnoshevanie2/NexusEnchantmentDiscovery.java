package dev.govnoshevanie2;

import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.Level;

/** Acquisition context only. Saved enchantments and their native effects stay globally usable. */
public final class NexusEnchantmentDiscovery {
    private static final ScopedValue<Identifier> DIMENSION = ScopedValue.newInstance();
    private static final ScopedValue<Integer> UPGRADED = ScopedValue.newInstance();
    private NexusEnchantmentDiscovery() {}

    public static <T> T in(Level level, Supplier<T> action) {
        Identifier dimension = null;
        if (level instanceof ServerLevel serverLevel) {
            var profile = NexusWorlds.profile(serverLevel);
            if (profile != null && profile.dimension().equals(level.dimension()))
                dimension = profile.dimension().identifier();
        }
        return inDimension(dimension, level.registryAccess(), action);
    }

    // Package access also permits native probes without opening or generating chunks.
    static <T> T inDimension(Identifier dimension, Supplier<T> action) {
        return inDimension(dimension, null, action);
    }

    static <T> T inDimension(Identifier dimension, RegistryAccess registries, Supplier<T> action) {
        int upgraded=0;
        if(dimension!=null&&registries!=null&&dimension.getPath().endsWith("/world")){
            String base=dimension.getPath().substring(0,dimension.getPath().length()-6)+"/enchantment/v";
            for(int version:new int[]{4,3})if(registries.lookupOrThrow(Registries.ENCHANTMENT).get(ResourceKey.create(Registries.ENCHANTMENT,
                    Identifier.fromNamespaceAndPath(dimension.getNamespace(),base+version+"/0"))).isPresent()){upgraded=version;break;}
        }
        return ScopedValue.where(DIMENSION, dimension == null
                ? Identifier.withDefaultNamespace("overworld") : dimension).where(UPGRADED, upgraded).call(action::get);
    }

    public static boolean allowed(Holder<Enchantment> enchantment) {
        return enchantment.unwrapKey().map(key -> allowed(key.identifier(),
                DIMENSION.isBound() ? DIMENSION.get() : null) && currentGeneration(key.identifier(),
                        UPGRADED.isBound() ? UPGRADED.get() : 0)).orElse(true);
    }

    static boolean allowed(Identifier enchantment, Identifier dimension) {
        if (!enchantment.getNamespace().equals(Govnoshevanie2.ID)) return true;
        String path = enchantment.getPath();
        if (!path.startsWith("nexus/")) return true;
        int separator = path.indexOf('/', "nexus/".length());
        if (separator < 0 || !path.startsWith("enchantment/", separator + 1)) return true;
        return dimension != null && dimension.getNamespace().equals(Govnoshevanie2.ID)
                && dimension.getPath().equals(path.substring(0, separator) + "/world");
    }

    public static Stream<Holder<Enchantment>> filter(Stream<Holder<Enchantment>> pool) {
        // Capture the context now: a stream can be consumed after its caller returns.
        Identifier dimension = DIMENSION.isBound() ? DIMENSION.get() : null;
        int upgraded = UPGRADED.isBound() ? UPGRADED.get() : 0;
        return pool.filter(holder -> holder.unwrapKey()
                .map(key -> allowed(key.identifier(), dimension) && currentGeneration(key.identifier(), upgraded)).orElse(true));
    }

    private static boolean currentGeneration(Identifier id, int upgraded) {
        return upgraded==0 || !id.getNamespace().equals(Govnoshevanie2.ID)
                || !id.getPath().startsWith("nexus/") || !id.getPath().contains("/enchantment/")
                || id.getPath().contains("/enchantment/v"+upgraded+"/");
    }
}
