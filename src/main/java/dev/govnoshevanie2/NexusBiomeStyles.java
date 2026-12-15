package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;

import static dev.govnoshevanie2.NexusJson.object;

/** Deterministic biome ecology selection and native surface material rules for Nexus worlds. */
final class NexusBiomeStyles {
    private static final long FORK_STREAM = 0x4e585f464f524b53L;
    private static final long PALETTE_STREAM = 0x4e585f50414c4554L;

    private NexusBiomeStyles() {}

    /** One hundred distinct three-rock combinations, without recoloring familiar grass/sand/snow. */
    static List<BlockState> geology(long seed,int index,boolean fork){
        if(!fork){var p=NexusPalette.solids();int start=permutedIndex(seed,index,p.size());
            return List.of(p.get(start),p.get((start+1)%p.size()),p.get((start+2)%p.size()));}
        var rocks=List.of(Blocks.STONE,Blocks.ANDESITE,Blocks.GRANITE,Blocks.DIORITE,Blocks.TUFF,
            Blocks.DEEPSLATE,Blocks.CALCITE,Blocks.BLACKSTONE,Blocks.BASALT,Blocks.DRIPSTONE_BLOCK);
        int selection=(int)Math.floorMod(NexusTerrainRules.mix(seed)+index,120);
        for(int a=0;a<8;a++)for(int b=a+1;b<9;b++)for(int c=b+1;c<10;c++)
            if(selection--==0)return List.of(rocks.get(a).defaultBlockState(),rocks.get(b).defaultBlockState(),rocks.get(c).defaultBlockState());
        throw new AssertionError("Missing geological combination");
    }

    /** Selects the recognizable Overworld branch using a stream independent of compiler draw order. */
    static boolean isOverworldFork(long seed) {
        return NexusAtlasRules.overworldFork(seed);
    }

    /** Returns stable vanilla Overworld prototypes, or all vanilla prototypes for wild biomes. */
    static List<Holder.Reference<Biome>> templates(List<Holder.Reference<Biome>> biomes,
                                                   boolean overworldFork) {
        return biomes.stream()
                .filter(holder -> holder.key().identifier().getNamespace().equals("minecraft"))
                .filter(holder -> !overworldFork || holder.is(BiomeTags.IS_OVERWORLD))
                .sorted(Comparator.comparing(holder -> holder.key().identifier().toString()))
                .toList();
    }

    /** Builds native material-rule JSON for recognizable fork surfaces or a unique wild palette. */
    static JsonObject surfaceRule(Identifier templateId, long seed, int biomeIndex, boolean fork) {
        BlockState top;
        BlockState middle;
        if (fork) {
            BlockState[] pair = overworldSurface(templateId);
            top = pair[0];
            middle = pair[1];
        } else {
            List<BlockState> palette = NexusPalette.solids();
            if (palette.size() < 100) throw new IllegalStateException("Nexus surface palette needs 100 blocks");
            int topIndex = permutedIndex(seed, biomeIndex, palette.size());
            int middleIndex = permutedIndex(seed ^ PALETTE_STREAM, biomeIndex, palette.size());
            if (middleIndex == topIndex) middleIndex = (middleIndex + 1) % palette.size();
            top = palette.get(topIndex);
            middle = palette.get(middleIndex);
        }

        JsonArray layers = new JsonArray();
        layers.add(depthRule(0, top));
        layers.add(depthRule(1, middle));
        return object("type", "minecraft:sequence", "sequence", layers);
    }

    private static JsonObject depthRule(int offset, BlockState state) {
        return object("type", "minecraft:condition",
                "if_true", object("type", "minecraft:stone_depth", "offset", offset,
                        "add_surface_depth", false, "secondary_depth_range", 0, "surface_type", "floor"),
                "then_run", object("type", "minecraft:block", "result_state",
                        BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()));
    }

    private static BlockState[] overworldSurface(Identifier id) {
        String path = id.getPath();
        if (path.contains("badlands")) return new BlockState[]{Blocks.RED_SAND.defaultBlockState(), Blocks.RED_SANDSTONE.defaultBlockState()};
        if (path.contains("desert") || path.equals("beach") || path.equals("snowy_beach"))
            return new BlockState[]{Blocks.SAND.defaultBlockState(), Blocks.SANDSTONE.defaultBlockState()};
        if (path.equals("stony_shore")) return new BlockState[]{Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState()};
        if (path.contains("ocean") || path.equals("river") || path.equals("frozen_river"))
            return new BlockState[]{Blocks.GRAVEL.defaultBlockState(), Blocks.STONE.defaultBlockState()};
        if (path.contains("mushroom")) return new BlockState[]{Blocks.MYCELIUM.defaultBlockState(), Blocks.DIRT.defaultBlockState()};
        if (path.contains("swamp")) return new BlockState[]{Blocks.MUD.defaultBlockState(), Blocks.CLAY.defaultBlockState()};
        if (path.contains("snow") || path.contains("frozen") || path.equals("grove"))
            return new BlockState[]{Blocks.SNOW_BLOCK.defaultBlockState(), Blocks.DIRT.defaultBlockState()};
        if (path.contains("taiga") || path.contains("old_growth_pine") || path.contains("old_growth_spruce"))
            return new BlockState[]{Blocks.PODZOL.defaultBlockState(), Blocks.DIRT.defaultBlockState()};
        return new BlockState[]{Blocks.GRASS_BLOCK.defaultBlockState(), Blocks.DIRT.defaultBlockState()};
    }

    /** An affine permutation makes the top material unique for all supported indices (2..100). */
    private static int permutedIndex(long seed, int index, int size) {
        if (index < 0 || index >= 100) throw new IllegalArgumentException("Nexus biome index outside 0..99");
        var random = new SplittableRandom(NexusTerrainRules.mix(seed ^ PALETTE_STREAM));
        int start = random.nextInt(size);
        int step = random.nextInt(1, size);
        while (gcd(step, size) != 1) step = step == size - 1 ? 1 : step + 1;
        return (int) Math.floorMod(start + (long) step * index, size);
    }

    private static int gcd(int a, int b) {
        while (b != 0) { int next = a % b; a = b; b = next; }
        return a;
    }
}
