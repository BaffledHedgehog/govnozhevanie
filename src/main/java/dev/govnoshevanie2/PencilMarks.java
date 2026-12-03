package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.saveddata.maps.MapBanner;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapDecorationType;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/** Labels use vanilla banner icons and map synchronization, with no blocks or chunk loading. */
public final class PencilMarks {
    private PencilMarks() {}

    public interface MapAccess {
        boolean gv2$pencilMarksLoaded();
        void gv2$pencilMarksLoaded(boolean loaded);
        void gv2$addPencilDecoration(Holder<MapDecorationType> type, LevelAccessor level, String id,
                                   double x, double z, double rotation, Component name);
        void gv2$removePencilDecoration(String id);
        void gv2$setPencilDecorationPixels(String id, byte x, byte y);
    }

    private static final class Marks extends SavedData {
        static final Codec<Marks> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.unboundedMap(Codec.STRING, Marker.CODEC.listOf())
                        .optionalFieldOf("maps", Map.of()).forGetter(data -> data.maps)
        ).apply(instance, Marks::new));
        static final SavedDataType<Marks> TYPE = new SavedDataType<>(Govnoshevanie2.id("pencil_marks"),
                () -> new Marks(Map.of()), CODEC, DataFixTypes.LEVEL);
        final Map<String, List<Marker>> maps;

        Marks(Map<String, List<Marker>> maps) {
            this.maps = new HashMap<>(maps);
        }
    }

    /** Reads old MapBanner entries and stores cursor marks with precise world coordinates. */
    private record Marker(BlockPos pos, DyeColor color, Optional<Component> name,
                          Optional<Double> preciseX, Optional<Double> preciseZ, Optional<String> decorationId) {
        static final Codec<Marker> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockPos.CODEC.fieldOf("pos").forGetter(Marker::pos),
                DyeColor.CODEC.optionalFieldOf("color", DyeColor.WHITE).forGetter(Marker::color),
                ComponentSerialization.CODEC.lenientOptionalFieldOf("name").forGetter(Marker::name),
                Codec.DOUBLE.optionalFieldOf("world_x").forGetter(Marker::preciseX),
                Codec.DOUBLE.optionalFieldOf("world_z").forGetter(Marker::preciseZ),
                Codec.STRING.optionalFieldOf("decoration_id").forGetter(Marker::decorationId)
        ).apply(instance, Marker::new));

        double x() { return preciseX.orElse((double) pos.getX()); }
        double z() { return preciseZ.orElse((double) pos.getZ()); }
        String id() { return decorationId.orElseGet(() -> "gv2-pencil-" + pos.getX() + ":" + pos.getZ()); }
        Holder<MapDecorationType> type() {
            return new MapBanner(pos, color, name).getDecoration();
        }
    }

    private static Marks storage(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(Marks.TYPE);
    }

    public static InteractionResult mark(ServerPlayer player, ItemStack stack, DyeColor color, Component label) {
        MapId id = stack.get(DataComponents.MAP_ID);
        MapItemSavedData data = MapItem.getSavedData(id, player.level());
        if (data == null) return failure(player, "missing_map");
        if (data.locked) return failure(player, "locked_map");
        if (!data.dimension.equals(player.level().dimension())) return failure(player, "outside_map");
        BlockPos position = new BlockPos(player.getBlockX(), 0, player.getBlockZ());
        int scale = 1 << data.scale;
        if (Math.abs((position.getX() - (double) data.centerX) / scale) > 63
                || Math.abs((position.getZ() - (double) data.centerZ) / scale) > 63) {
            return failure(player, "outside_map");
        }
        Marks saved = storage(player.level());
        Marker marker = new Marker(position, color, Optional.of(label), Optional.empty(), Optional.empty(), Optional.empty());
        return saveMarker(player, id, data, marker, existing -> existing.pos().equals(position));
    }

    /** Marks the map pixel under a frame cursor, retaining sub-block coordinates across restarts. */
    public static InteractionResult markPixel(ServerPlayer player, ItemStack stack, DyeColor color,
                                              Component label, int pixelX, int pixelY) {
        MapId id = stack.get(DataComponents.MAP_ID);
        if (id == null) return failure(player, "missing_map");
        MapItemSavedData data = MapItem.getSavedData(id, player.level());
        if (data == null) return failure(player, "missing_map");
        if (data.locked) return failure(player, "locked_map");
        if (!data.dimension.equals(player.level().dimension())) return failure(player, "outside_map");
        if (pixelX < 0 || pixelX >= 128 || pixelY < 0 || pixelY >= 128) return InteractionResult.PASS;

        double scale = 1 << data.scale;
        double x = data.centerX + (pixelX + .5 - 64) * scale;
        double z = data.centerZ + (pixelY + .5 - 64) * scale;
        double targetX = 64 + (x - data.centerX) / scale;
        double targetY = 64 + (z - data.centerZ) / scale;
        Marker marker = new Marker(BlockPos.containing(x, 0, z), color, Optional.of(label), Optional.of(x), Optional.of(z),
                Optional.of(cursorDecorationId(x, z)));
        return saveMarker(player, id, data, marker, existing ->
                Math.abs(mapPixelX(data, existing) - targetX) < .25
                        && Math.abs(mapPixelY(data, existing) - targetY) < .25);
    }

    /** One persistence, native-limit and packet-update path for block and cursor marks. */
    private static InteractionResult saveMarker(ServerPlayer player, MapId id, MapItemSavedData data,
                                                Marker marker, Predicate<Marker> replace) {
        Marks saved = storage(player.level());
        List<Marker> existing = saved.maps.getOrDefault(id.key(), List.of());
        List<Marker> replaced = existing.stream().filter(replace).toList();
        if (replaced.size() == 1 && replaced.getFirst().equals(marker)) return InteractionResult.SUCCESS;

        long tracked = countTracked(data.getDecorations());
        long replacedTracked = replaced.stream().filter(old -> old.type().value().trackCount()).count();
        long addedTracked = marker.type().value().trackCount() ? 1 : 0;
        if (tracked - replacedTracked + addedTracked > MapItemSavedData.TRACKED_DECORATION_LIMIT) {
            return failure(player, "full_map");
        }

        List<Marker> updated = new ArrayList<>(existing.size() + 1 - replaced.size());
        for (Marker old : existing) {
            if (replace.test(old)) ((MapAccess) data).gv2$removePencilDecoration(old.id());
            else updated.add(old);
        }
        updated.add(marker);
        saved.maps.put(id.key(), List.copyOf(updated));
        saved.setDirty();
        add(data, player.level(), marker);
        CartographerBags.mapMarksChanged(id);
        return InteractionResult.SUCCESS;
    }

    /** Removes the nearest saved pencil mark for this exact map; other map icons are untouched. */
    public static InteractionResult removeNearest(ServerPlayer player, ItemStack stack) {
        MapId id = stack.get(DataComponents.MAP_ID);
        if (id == null) return InteractionResult.SUCCESS;
        MapItemSavedData data = MapItem.getSavedData(id, player.level());
        if (data == null || !data.dimension.equals(player.level().dimension())) return InteractionResult.SUCCESS;
        if (data.locked) return failure(player, "locked_map");
        Marks saved = storage(player.level());
        List<Marker> existing = saved.maps.get(id.key());
        if (existing == null || existing.isEmpty()) return InteractionResult.SUCCESS;

        int selected = -1;
        double bestDistance = Double.POSITIVE_INFINITY;
        double playerX = player.getX(), playerZ = player.getZ();
        for (int i = 0; i < existing.size(); i++) {
            Marker marker = existing.get(i);
            double dx = marker.x() - playerX, dz = marker.z() - playerZ;
            double distance = dx * dx + dz * dz;
            if (selected < 0 || distance < bestDistance
                    || distance == bestDistance && before(marker, existing.get(selected))) {
                selected = i;
                bestDistance = distance;
            }
        }
        removeMarker(player, data, id, existing, selected);
        return InteractionResult.SUCCESS;
    }

    /** Removes no more than one pencil mark within a three-pixel radius of the map cursor. */
    public static InteractionResult removeNearPixel(ServerPlayer player, ItemStack stack, int pixelX, int pixelY) {
        MapId id = stack.get(DataComponents.MAP_ID);
        if (id == null) return InteractionResult.SUCCESS;
        MapItemSavedData data = MapItem.getSavedData(id, player.level());
        if (data == null || !data.dimension.equals(player.level().dimension())) return InteractionResult.SUCCESS;
        if (data.locked) return failure(player, "locked_map");
        List<Marker> existing = storage(player.level()).maps.get(id.key());
        if (existing == null || existing.isEmpty()) return InteractionResult.SUCCESS;

        double cursorX = pixelX + .5, cursorY = pixelY + .5;
        int selected = -1;
        double best = 9.0000001;
        for (int i = 0; i < existing.size(); i++) {
            Marker marker = existing.get(i);
            double dx = mapPixelX(data, marker) - cursorX;
            double dz = mapPixelY(data, marker) - cursorY;
            double distance = dx * dx + dz * dz;
            if (distance <= 9 && (selected < 0 || distance < best
                    || distance == best && before(marker, existing.get(selected)))) {
                selected = i;
                best = distance;
            }
        }
        if (selected < 0) return InteractionResult.SUCCESS;
        removeMarker(player, data, id, existing, selected);
        return InteractionResult.SUCCESS;
    }

    private static void removeMarker(ServerPlayer player, MapItemSavedData data, MapId id,
                                     List<Marker> existing, int index) {
        Marker removed = existing.get(index);
        List<Marker> updated = new ArrayList<>(existing);
        updated.remove(index);
        Marks saved = storage(player.level());
        if (updated.isEmpty()) saved.maps.remove(id.key()); else saved.maps.put(id.key(), List.copyOf(updated));
        saved.setDirty();
        ((MapAccess)data).gv2$removePencilDecoration(removed.id());
        CartographerBags.mapMarksChanged(id);
    }

    private static boolean before(Marker first, Marker second) {
        return first.pos().getX() < second.pos().getX()
                || first.pos().getX() == second.pos().getX() && first.pos().getZ() < second.pos().getZ()
                || first.pos().equals(second.pos()) && first.id().compareTo(second.id()) < 0;
    }

    private static long countTracked(Iterable<MapDecoration> decorations) {
        long count = 0;
        for (MapDecoration decoration : decorations) if (decoration.type().value().trackCount()) count++;
        return count;
    }

    private static double mapPixelX(MapItemSavedData data, Marker marker) {
        return 64 + (marker.x() - data.centerX) / (1 << data.scale);
    }

    private static double mapPixelY(MapItemSavedData data, Marker marker) {
        return 64 + (marker.z() - data.centerZ) / (1 << data.scale);
    }

    private static String cursorDecorationId(double x, double z) {
        return "gv2-pencil-cursor:" + Long.toUnsignedString(Double.doubleToLongBits(x), 36)
                + ":" + Long.toUnsignedString(Double.doubleToLongBits(z), 36);
    }

    /** Called on native map lookup. A loaded map restores its marks only once, not every tick. */
    public static void restore(MapId id, Level level, MapItemSavedData data) {
        if (id == null || data == null || !(level instanceof ServerLevel serverLevel)) return;
        MapAccess access = (MapAccess) data;
        if (access.gv2$pencilMarksLoaded()) return;
        access.gv2$pencilMarksLoaded(true);
        for (Marker marker : storage(serverLevel).maps.getOrDefault(id.key(), List.of())) add(data, level, marker);
    }

    /** Native cartography gives scaled/locked maps a fresh ID; carry their persistent marks too. */
    public static void copy(ServerLevel level, MapId original, MapId result) {
        if (original == null || result == null || original.equals(result)) return;
        Marks saved = storage(level);
        List<Marker> markers = saved.maps.get(original.key());
        if (markers == null || markers.isEmpty()) return;
        MapItemSavedData data = MapItem.getSavedData(result, level);
        saved.maps.put(result.key(), markers);
        saved.setDirty();
        if (data != null) for (Marker marker : markers) add(data, level, marker);
    }

    private static void add(MapItemSavedData data, Level level, Marker marker) {
        int scale = 1 << data.scale;
        double x = Math.clamp(marker.x(), data.centerX - 63.0 * scale, data.centerX + 63.0 * scale);
        double z = Math.clamp(marker.z(), data.centerZ - 63.0 * scale, data.centerZ + 63.0 * scale);
        MapAccess access = (MapAccess) data;
        access.gv2$addPencilDecoration(marker.type(), level, marker.id(), x, z, 180, marker.name().orElse(null));
        byte pixelX = decorationCoordinate(marker, marker.x(), data.centerX, scale);
        byte pixelZ = decorationCoordinate(marker, marker.z(), data.centerZ, scale);
        access.gv2$setPencilDecorationPixels(marker.id(), pixelX, pixelZ);
    }

    private static byte decorationCoordinate(Marker marker, double world, int center, int scale) {
        float mapCoordinate = (float) (world - center) / scale;
        if (marker.preciseX().isPresent()) return (byte) Math.round(Math.clamp(mapCoordinate, -63.5f, 63.5f) * 2);
        if (mapCoordinate <= -63) return -128;
        if (mapCoordinate >= 63) return 127;
        return (byte) ((int) (mapCoordinate * 2 + .5f));
    }

    private static InteractionResult failure(ServerPlayer player, String reason) {
        player.sendSystemMessage(Component.translatable("text.govnoshevanie2.pencil." + reason), true);
        return InteractionResult.FAIL;
    }
}
