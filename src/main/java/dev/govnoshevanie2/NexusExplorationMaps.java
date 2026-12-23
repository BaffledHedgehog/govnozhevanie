package dev.govnoshevanie2;

import java.util.LinkedHashSet;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.Structure;

/** Exploration maps use structures actually placed by this dimension's generator, never feature/biome tags. */
public final class NexusExplorationMaps {
    private NexusExplorationMaps() {}

    public static HolderSet<Structure> destination(ServerLevel level, HolderSet<Structure> inherited) {
        if (NexusWorlds.profile(level) == null) return inherited;
        var biomes = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
        var biomeKeys = new java.util.HashSet<net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome>>();
        for (var biome : biomes) biome.unwrapKey().ifPresent(biomeKeys::add);
        var targets = new LinkedHashSet<Holder<Structure>>();
        for (var set : level.getChunkSource().getGeneratorState().possibleStructureSets()) {
            for (var entry : set.value().structures()) {
                var structure = entry.structure();
                if (structure.value().biomes().stream().anyMatch(biome -> biomes.contains(biome)
                        || biome.unwrapKey().map(biomeKeys::contains).orElse(false))) targets.add(structure);
            }
        }
        return HolderSet.direct(java.util.List.copyOf(targets));
    }
}
