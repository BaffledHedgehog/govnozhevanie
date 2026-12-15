package dev.govnoshevanie2.mixin;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LevelChunkSection.class)
public interface NexusLevelSectionAccess {
    @Invoker("<init>")
    static LevelChunkSection nexus$copy(LevelChunkSection original) {
        throw new AssertionError();
    }

    @Accessor("biomes")
    void nexus$setBiomes(PalettedContainerRO<Holder<Biome>> biomes);
}
