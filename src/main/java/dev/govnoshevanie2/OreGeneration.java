package dev.govnoshevanie2;

import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;

public final class OreGeneration {
    public static final TagKey<Biome> BIOMES = TagKey.create(Registries.BIOME, Govnoshevanie2.id("has_serenotenous_ore"));
    public static final MapCodec<SurfaceOreFeature> CODEC = MapCodec.unit(SurfaceOreFeature::new);
    public static final TagKey<Biome> UNREACHABLE_BIOMES = TagKey.create(Registries.BIOME,
            Govnoshevanie2.id("has_unreachable_shale"));
    public static final MapCodec<UnreachableShaleFeature> UNREACHABLE_CODEC = MapCodec.unit(UnreachableShaleFeature::new);
    public static void initialize() {
        Registry.register(BuiltInRegistries.FEATURE_TYPE, Govnoshevanie2.id("surface_ore"), CODEC);
        BiomeModifications.addFeature(BiomeSelectors.tag(BIOMES), GenerationStep.Decoration.TOP_LAYER_MODIFICATION,
                ResourceKey.create(Registries.PLACED_FEATURE, Govnoshevanie2.id("serenotenous_ore")));
        Registry.register(BuiltInRegistries.FEATURE_TYPE, Govnoshevanie2.id("unreachable_shale"), UNREACHABLE_CODEC);
        BiomeModifications.addFeature(BiomeSelectors.tag(UNREACHABLE_BIOMES), GenerationStep.Decoration.TOP_LAYER_MODIFICATION,
                ResourceKey.create(Registries.PLACED_FEATURE, Govnoshevanie2.id("unreachable_shale")));
    }
}
