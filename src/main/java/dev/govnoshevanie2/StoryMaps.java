package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.material.MapColor;

import javax.imageio.ImageIO;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Persistent map images and the bounded nearest-ore-biome map locator. */
public final class StoryMaps {
    private static final Identifier MAP_IDS_KEY = Govnoshevanie2.id("story_map_ids");
    private static final SavedDataType<StoryMapIds> MAP_IDS_TYPE = new SavedDataType<>(MAP_IDS_KEY,
            StoryMapIds::new, StoryMapIds.CODEC, DataFixTypes.LEVEL);
    private static final TagKey<Biome> ORE_BIOMES = TagKey.create(Registries.BIOME,
            Govnoshevanie2.id("has_serenotenous_ore"));
    private static final Identifier[] IMAGE_IDS = {
            Govnoshevanie2.id("magnetic_generator"), Govnoshevanie2.id("storm_safety"), Govnoshevanie2.id("explosion_generator")
    };
    private static final byte[][] COLOR_CACHE = new byte[IMAGE_IDS.length][];
    private static ResourceManager cachedManager;
    private static final PaletteColor[] PALETTE = createPalette();

    static {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.END_DATA_PACK_RELOAD.register(
                (server, resourceManager, success) -> {
                    if (!success) return;
                    cachedManager = null;
                    Arrays.fill(COLOR_CACHE, null);
                    for (ServerLevel level : server.getAllLevels()) {
                        for (int image = 0; image < IMAGE_IDS.length; image++) {
                            byte[] pixels = imagePixels(resourceManager, image);
                            if (pixels == null) continue;
                            MapId id = storedMapId(level, image);
                            if (id == null) continue;
                            MapItemSavedData data = level.getMapData(id);
                            if (data != null) updateMapPixels(data, pixels);
                        }
                    }
                });
    }

    private StoryMaps() {}
    public static void initialize() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            for (ServerLevel level : server.getAllLevels()) {
                for (int image = 0; image < IMAGE_IDS.length; image++) {
                    MapId id = storedMapId(level, image);
                    if (id == null) continue;
                    byte[] pixels = imagePixels(server.getResourceManager(), image);
                    MapItemSavedData data = level.getMapData(id);
                    if (data != null && pixels != null) updateMapPixels(data, pixels);
                }
            }
        });
    }

    public static ItemStack instruction(ServerLevel level, Item item) {
        int image = item == Content.MAGNETIC_GENERATOR_INSTRUCTION ? 0
                : item == Content.STORM_SAFETY_INSTRUCTION ? 1 : item == Content.EXPLOSION_GENERATOR_INSTRUCTION ? 2 : -1;
        if (image < 0) throw new IllegalArgumentException("Unsupported story map item: " + item);

        byte[] pixels = imagePixels(level, image);
        if (pixels == null) return ItemStack.EMPTY;
        MapId id = mapId(level, image);
        MapItemSavedData data = level.getMapData(id);
        if (data == null) {
            data = MapItemSavedData.createFresh(0, 0, (byte) 0, false, false, level.dimension()).locked();
            level.setMapData(id, data);
        }
        updateMapPixels(data, pixels);
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.MAP_ID, id);
        return stack;
    }

    /** Returns empty when the biome search finds no tagged biome within its fixed search bounds. */
    public static Optional<ItemStack> platinum(ServerLevel level, BlockPos origin) {
        Optional<com.mojang.datafixers.util.Pair<BlockPos, Holder<Biome>>> found;
        try {
            found = Optional.ofNullable(level.findClosestBiome3d(holder -> holder.is(ORE_BIOMES),
                    origin, 6_400, 32, 64));
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
        if (found.isEmpty()) return Optional.empty();

        BlockPos target = found.get().getFirst();
        ItemStack map = MapItem.create(level, target.getX(), target.getZ(), (byte) 2, true, false);
        MapItem.renderBiomePreviewMap(level, map);
        MapItemSavedData data = MapItem.getSavedData(map, level);
        if (data == null) return Optional.empty();
        MapItemSavedData.addTargetDecoration(map, target, "platinum_deposits", MapDecorationTypes.TARGET_X);
        return Optional.of(map.transmuteCopy(Content.PLATINUM_DEPOSITS_MAP));
    }

    private static MapId storedMapId(ServerLevel level, int image) {
        StoryMapIds ids = level.getDataStorage().get(MAP_IDS_TYPE);
        if (ids == null) return null;
        int rawId = ids.ids.get(image);
        return rawId < 0 ? null : new MapId(rawId);
    }

    private static MapId mapId(ServerLevel level, int image) {
        StoryMapIds ids = level.getDataStorage().computeIfAbsent(MAP_IDS_TYPE);
        int rawId = ids.ids.get(image);
        if (rawId < 0) {
            MapId allocated = level.getFreeMapId();
            ids.ids.set(image, allocated.id());
            ids.setDirty();
            rawId = allocated.id();
        }
        return new MapId(rawId);
    }

    private static byte[] imagePixels(ServerLevel level, int image) {
        return imagePixels(level.getServer().getResourceManager(), image);
    }

    private static byte[] imagePixels(ResourceManager manager, int image) {
        if (manager != cachedManager) {
            Arrays.fill(COLOR_CACHE, null);
            cachedManager = manager;
        }
        if (COLOR_CACHE[image] != null) return COLOR_CACHE[image];
        Identifier resourceId = Identifier.fromNamespaceAndPath("govnoshevanie2",
                "map_images/" + IMAGE_IDS[image].getPath() + ".png");
        try {
            var resource = manager.getResource(resourceId);
            if (resource.isEmpty()) return null;
            BufferedImage png;
            try (var input = resource.get().open()) {
                png = ImageIO.read(input);
            }
            if (png == null) return null;
            if (png.getWidth() != 128 || png.getHeight() != 128) {
                BufferedImage resized = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
                var graphics = resized.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                            RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    graphics.drawImage(png, 0, 0, 128, 128, null);
                } finally {
                    graphics.dispose();
                    png.flush();
                }
                png = resized;
            }
            byte[] pixels = new byte[128 * 128];
            for (int y = 0; y < 128; y++) {
                for (int x = 0; x < 128; x++) {
                    int argb = png.getRGB(x, y);
                    pixels[y * 128 + x] = (byte) (argb >>> 24 == 0 ? 0 : nearestColor(argb));
                }
            }
            png.flush();
            COLOR_CACHE[image] = pixels;
            return pixels;
        } catch (IOException exception) {
            return null;
        }
    }

    private static void updateMapPixels(MapItemSavedData data, byte[] pixels) {
        if (Arrays.equals(data.colors, pixels)) return;
        for (int i = 0; i < pixels.length; i++) {
            if (data.colors[i] != pixels[i]) data.setColor(i & 127, i >> 7, pixels[i]);
        }
    }

    private static int nearestColor(int argb) {
        int red = (argb >>> 16) & 0xff;
        int green = (argb >>> 8) & 0xff;
        int blue = argb & 0xff;
        int bestDistance = Integer.MAX_VALUE;
        int best = 0;
        for (PaletteColor color : PALETTE) {
            int dr = red - color.red;
            int dg = green - color.green;
            int db = blue - color.blue;
            int distance = dr * dr + dg * dg + db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = color.packed;
            }
        }
        return best;
    }

    private static PaletteColor[] createPalette() {
        ArrayList<PaletteColor> colors = new ArrayList<>(255);
        // 26.3's native palette has IDs 0..61; ID zero is the transparent NONE color.
        for (int packed = 4; packed < 62 * 4; packed++) {
            int argb = MapColor.getColorFromPackedId(packed);
            colors.add(new PaletteColor(packed, (argb >>> 16) & 0xff, (argb >>> 8) & 0xff, argb & 0xff));
        }
        return colors.toArray(PaletteColor[]::new);
    }

    private record PaletteColor(int packed, int red, int green, int blue) {}

    private static final class StoryMapIds extends SavedData {
        private static final Codec<StoryMapIds> CODEC = Codec.INT.listOf().xmap(
                StoryMapIds::new, value -> List.copyOf(value.ids));
        private final ArrayList<Integer> ids;

        private StoryMapIds() {
            this(List.of());
        }

        private StoryMapIds(List<Integer> values) {
            ids = new ArrayList<>(IMAGE_IDS.length);
            for (int i = 0; i < IMAGE_IDS.length; i++) ids.add(i < values.size() ? values.get(i) : -1);
        }
    }
}
