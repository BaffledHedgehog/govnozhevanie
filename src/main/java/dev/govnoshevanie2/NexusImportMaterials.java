package dev.govnoshevanie2;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Conservative source-material suggestions for offline Nexus import audits.
 *
 * <p>These suggestions are evidence for explicit per-import remap files only.
 * They are never used as runtime fallback behavior. Unknown machines and other
 * ambiguous interactive blocks deliberately produce no suggestion.</p>
 */
public final class NexusImportMaterials {
    private NexusImportMaterials() {}

    /**
     * A vanilla analog and the reason it is suggested. The importer must keep
     * block-entity payloads separate; this record never rewrites or drops them.
     */
    public record Proposal(String blockId, String reason, boolean requiresBlockEntityDataPreservation) {}

    /** Returns the proposed registered vanilla block ID when a safe analog exists. */
    public static Optional<String> propose(String sourceId, Map<String, String> requiredProperties) {
        return proposeWithEvidence(sourceId, requiredProperties).map(Proposal::blockId);
    }

    /** Returns an analog with a short audit reason and block-entity preservation flag. */
    public static Optional<Proposal> proposeWithEvidence(String sourceId,
                                                          Map<String, String> requiredProperties) {
        if (sourceId == null || sourceId.isBlank() || requiredProperties == null) return Optional.empty();
        String normalized = sourceId.trim().toLowerCase(Locale.ROOT);
        int stateStart = normalized.indexOf('[');
        if (stateStart >= 0) normalized = normalized.substring(0, stateStart);
        String path = pathOf(normalized);
        if (path.isEmpty()) return Optional.empty();

        // Preserve exact vanilla identities when they are registered and their
        // requested state properties can be represented exactly.
        if (normalized.startsWith("minecraft:")) {
            Block exact = vanillaBlock(path);
            if (exact != null && supportsRequiredProperties(exact, requiredProperties)) {
                boolean blockEntity = exact.defaultBlockState().hasBlockEntity();
                return Optional.of(new Proposal("minecraft:" + path,
                        blockEntity ? "Source already names this registered vanilla block; preserve its block-entity data separately."
                                : "Source already names this registered vanilla block; state properties are representable.",
                        blockEntity));
            }
        }

        String target = analogPath(path, requiredProperties);
        if (target == null) return Optional.empty();
        Block block = vanillaBlock(target);
        if (block == null || !supportsRequiredProperties(block, requiredProperties)) return Optional.empty();
        boolean blockEntity = block.defaultBlockState().hasBlockEntity();
        return Optional.of(new Proposal("minecraft:" + target, reasonFor(path, target, blockEntity), blockEntity));
    }

    private static String analogPath(String path, Map<String, String> properties) {
        String p = path.replace('-', '_');

        // Interactive blocks need a clear native counterpart. Never map an
        // unknown machine/controller/pipe merely because it looks solid.
        if (hasToken(p, "pot", "planter", "vase")) return null;
        if (hasToken(p, "spawner")) return "spawner";
        if (hasAllTokens(p, "ender", "chest")) return "ender_chest";
        if (hasAllTokens(p, "trapped", "chest")) return "trapped_chest";
        if (hasToken(p, "chest")) return "chest";
        if (hasToken(p, "barrel")) return "barrel";
        if (hasToken(p, "hanging_sign") || hasAllTokens(p, "wall", "hanging", "sign")) return "oak_hanging_sign";
        if (hasAllTokens(p, "wall", "sign")) return "oak_wall_sign";
        if (hasToken(p, "sign")) return "oak_sign";
        if (hasAny(p, "blast_furnace")) return "blast_furnace";
        if (hasAny(p, "smoker")) return "smoker";
        if (hasAny(p, "furnace", "kiln")) return "furnace";
        if (hasAny(p, "hopper")) return "hopper";
        if (hasAny(p, "dispenser")) return "dispenser";
        if (hasAny(p, "dropper")) return "dropper";
        if (hasAny(p, "lectern")) return "lectern";
        if (hasAny(p, "beehive", "bee_nest")) return "beehive";
        if (hasAny(p, "crafting_table", "workbench")) return "crafting_table";
        if (hasAny(p, "loom")) return "loom";
        if (hasAny(p, "stonecutter")) return "stonecutter";
        if (hasAny(p, "cartography_table")) return "cartography_table";
        if (hasAny(p, "smithing_table")) return "smithing_table";
        if (hasAny(p, "grindstone")) return "grindstone";
        if (hasAny(p, "anvil")) return "anvil";
        if (hasToken(p, "ladder")) return "ladder";
        if (hasToken(p, "bed")) return "white_bed";
        if (looksLikeUnmappedMachine(p)) return null;

        // Ore blocks retain ore geometry. Unknown copper-like ores use iron;
        // deepslate context is retained where possible.
        if (hasToken(p, "ore")) {
            return p.contains("deepslate") ? "deepslate_iron_ore" : "iron_ore";
        }

        if (hasToken(p, "leaves", "leaf")) return "oak_leaves";
        if (hasToken(p, "log", "wood", "stem", "hyphae", "trunk", "bark")) {
            boolean stripped = p.contains("stripped");
            boolean wood = (hasToken(p, "wood", "hyphae", "bark") && !hasToken(p, "log", "stem")) || p.endsWith("_bark");
            if (stripped) return wood ? "stripped_oak_wood" : "stripped_oak_log";
            return wood ? "oak_wood" : "oak_log";
        }
        if (hasToken(p, "sapling")) return "oak_sapling";

        String woodKind = woodKind(p);
        if (hasAny(p, "fence_gate", "gate")) return woodKind + "_fence_gate";
        if (hasAny(p, "fence")) return woodKind + "_fence";
        if (hasAny(p, "trapdoor")) return woodKind + "_trapdoor";
        if (hasAny(p, "door")) return woodKind + "_door";
        if (hasAny(p, "stairs")) return stairAnalog(p, woodKind);
        if (hasAny(p, "slab")) return slabAnalog(p, woodKind);
        if (hasAny(p, "wall")) return wallAnalog(p);

        if (hasAny(p, "tall_flower", "double_plant", "tall_plant")
                || (properties.containsKey("half") && hasAny(p, "flower", "plant"))) {
            return "sunflower";
        }
        if (hasToken(p, "poppy", "flower", "blossom", "petal")) return "poppy";
        if (hasToken(p, "dandelion", "buttercup")) return "dandelion";
        if (hasToken(p, "blue_orchid", "orchid")) return "blue_orchid";
        if (hasToken(p, "mushroom")) return p.contains("brown") ? "brown_mushroom" : "red_mushroom";
        if (hasToken(p, "fern")) return properties.containsKey("half") ? "large_fern" : "fern";
        if (hasToken(p, "tall_grass", "double_grass")) return "tall_grass";
        if (hasToken(p, "grass")) return "short_grass";
        if (hasAny(p, "lily_pad", "water_lily")) return "lily_pad";
        if (hasToken(p, "cactus")) return "cactus";
        if (hasToken(p, "sugar_cane", "reed")) return "sugar_cane";
        if (hasToken(p, "vine")) return "vine";
        if (hasAny(p, "crop", "wheat", "grain")) return "wheat";

        // Common block shapes/materials with a clear vanilla geometry analog.
        if (hasAny(p, "planks", "board", "timber")) return "oak_planks";
        if (hasAny(p, "mossy_cobble")) return "mossy_cobblestone";
        if (hasAny(p, "cobblestone", "cobble")) return "cobblestone";
        if (hasAny(p, "stone_brick")) return "stone_bricks";
        if (hasAny(p, "brick")) return "bricks";
        if (hasAny(p, "sandstone")) return p.contains("red") ? "red_sandstone" : "sandstone";
        if (hasAny(p, "deepslate")) return "deepslate";
        if (hasAny(p, "blackstone")) return "blackstone";
        if (hasAny(p, "basalt")) return "basalt";
        if (hasAny(p, "granite")) return "granite";
        if (hasAny(p, "diorite")) return "diorite";
        if (hasAny(p, "andesite")) return "andesite";
        if (hasAny(p, "limestone", "marble", "slate", "chalk", "concrete", "cement", "plaster")
                && hasAny(p, "block", "stone", "brick", "tile", "slab", "stairs", "wall")) return "stone";
        if (hasAllTokens(p, "glass", "pane")) return "glass_pane";
        if (hasAny(p, "glass")) return "glass";
        if (hasAny(p, "terracotta", "clay")) return "terracotta";
        if (hasAny(p, "sand")) return p.contains("red") ? "red_sand" : "sand";
        if (hasAny(p, "gravel")) return "gravel";
        if (hasAny(p, "ice")) return p.contains("packed") ? "packed_ice" : "ice";
        if (hasAny(p, "wool", "fabric", "cloth")) return "white_wool";
        if (hasToken(p, "ore", "metal")) return p.contains("deepslate") ? "deepslate_iron_ore" : "iron_ore";

        // A named solid-material block may safely retain a simple full-cube
        // shape. Names that suggest interaction are rejected above.
        if (p.endsWith("_block") && hasAny(p, "copper", "tin", "silver", "lead", "zinc", "bronze", "steel", "nickel", "aluminum", "aluminium")) return "iron_block";
        if (hasAny(p, "stone", "rock", "marble", "limestone", "basalt", "slate", "ore_block", "metal_block")) {
            return "stone";
        }
        return null;
    }

    private static String stairAnalog(String path, String woodKind) {
        String material = stoneMaterial(path);
        return material == null ? woodKind + "_stairs" : material + "_stairs";
    }

    private static String slabAnalog(String path, String woodKind) {
        String material = stoneMaterial(path);
        return material == null ? woodKind + "_slab" : material + "_slab";
    }

    private static String wallAnalog(String path) {
        String material = stoneMaterial(path);
        return material == null || material.equals("stone") ? "cobblestone_wall" : material + "_wall";
    }

    private static String stoneMaterial(String path) {
        if (path.contains("mossy_cobble")) return "mossy_cobblestone";
        if (path.contains("cobble")) return "cobblestone";
        if (path.contains("stone_brick")) return "stone_brick";
        for (String material : new String[]{"red_sandstone", "sandstone", "brick", "granite", "diorite", "andesite",
                "deepslate_brick", "deepslate_tile", "deepslate", "blackstone", "mud_brick", "nether_brick",
                "prismarine", "end_stone_brick", "purpur", "quartz", "stone"}) {
            if (path.contains(material)) return material;
        }
        return null;
    }

    private static String woodKind(String path) {
        for (String wood : new String[]{"spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak", "bamboo"}) {
            if (path.contains(wood)) return wood;
        }
        return "oak";
    }

    private static boolean looksLikeUnmappedMachine(String path) {
        return hasAny(path, "machine", "generator", "controller", "conveyor", "pipe", "pump", "engine",
                "battery", "capacitor", "motor", "gearbox", "transmitter", "terminal", "switch", "relay",
                "reactor", "crusher", "drill", "cable", "wire", "solar_panel", "solar_array");
    }


    private static String reasonFor(String sourcePath, String targetPath, boolean blockEntity) {
        if (blockEntity) {
            return "Matched native interactive block by explicit source role; preserve source block-entity data separately.";
        }
        if (sourcePath.contains("ore")) return "Mapped an ore-shaped source block to native iron ore; retained deepslate context when present.";
        if (hasAny(sourcePath, "log", "wood", "stem", "hyphae", "trunk", "bark")) return "Mapped tree trunk geometry to oak log/wood while preserving supported axis state.";
        if (hasAny(sourcePath, "leaves", "leaf")) return "Mapped foliage to oak leaves while preserving supported leaf states.";
        if (hasAny(sourcePath, "stairs", "slab", "fence", "door", "trapdoor", "wall")) return "Mapped a recognizable vanilla block shape to a registered vanilla shape analog.";
        if (hasAny(sourcePath, "flower", "blossom", "petal", "plant", "grass", "fern")) return "Mapped recognizable flora to a vanilla plant of matching single/tall geometry.";
        return "Mapped a recognizable solid material or shape to a registered vanilla block.";
    }

    private static String pathOf(String id) {
        int colon = id.indexOf(':');
        String path = colon < 0 ? id : id.substring(colon + 1);
        return path.replaceAll("[^a-z0-9_./-]", "");
    }

    private static boolean hasToken(String text, String... needles) {
        String delimited = "_" + text.replace('.', '_').replace('-', '_').replace('/', '_') + "_";
        for (String needle : needles) {
            String token = "_" + needle.replace('.', '_').replace('-', '_').replace('/', '_') + "_";
            if (delimited.contains(token)) return true;
        }
        return false;
    }

    private static boolean hasAllTokens(String text, String... needles) {
        for (String needle : needles) if (!hasToken(text, needle)) return false;
        return true;
    }

    private static boolean hasAny(String text, String... needles) {
        for (String needle : needles) if (text.contains(needle)) return true;
        return false;
    }

    private static Block vanillaBlock(String path) {
        try {
            Identifier id = Identifier.parse("minecraft:" + path);
            return BuiltInRegistries.BLOCK.getOptional(id).filter(block -> block != Blocks.AIR).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static boolean supportsRequiredProperties(Block block, Map<String, String> requiredProperties) {
        BlockState state = block.defaultBlockState();
        for (var entry : requiredProperties.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) return false;
            Property<?> property = state.getBlock().getStateDefinition().getProperty(entry.getKey());
            if (property == null || !accepts(property, entry.getValue())) return false;
        }
        return true;
    }

    private static <T extends Comparable<T>> boolean accepts(Property<T> property, String value) {
        return property.getValue(value).isPresent();
    }
}

