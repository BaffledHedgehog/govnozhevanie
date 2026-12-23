package dev.govnoshevanie2;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;

/** Admission for ambient spawn attempts; never applied by entity factories or explicit summons. */
public final class NexusBossSpawns {
    private NexusBossSpawns() {}
    public static boolean isBoss(EntityType<?> type) {
        return type==EntityTypes.WARDEN||type==EntityTypes.ENDER_DRAGON||type==EntityTypes.WITHER;
    }
    public static boolean allow(boolean nexus,EntityType<?> type,RandomSource random) {
        return !nexus||!isBoss(type)||random.nextInt(10)==0;
    }
    public static boolean allow(ServerLevel level,Identifier id,RandomSource random) {
        // Resolve aliases through their actual native species, including the two
        // persisted special slots and phantom dragons in already existing worlds.
        boolean nexus=NexusProfile.isNexus(level.dimension());
        return !nexus||allow(true,NexusEntitySpawning.type(level,id),random);
    }
}
