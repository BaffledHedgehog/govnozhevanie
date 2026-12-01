package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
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
import net.minecraft.world.level.saveddata.maps.MapDecorationType;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Labels use vanilla banner icons and map synchronization, with no blocks or chunk loading. */
public final class PencilMarks {
    private PencilMarks() {}

    public interface MapAccess {
        boolean gv2$pencilMarksLoaded();
        void gv2$pencilMarksLoaded(boolean loaded);
        void gv2$addPencilDecoration(Holder<MapDecorationType> type, LevelAccessor level, String id,
                                   double x, double z, double rotation, Component name);
    }

    private static final class Marks extends SavedData {
        static final Codec<Marks> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.unboundedMap(Codec.STRING, MapBanner.CODEC.listOf())
                        .optionalFieldOf("maps", Map.of()).forGetter(data -> data.maps)
        ).apply(instance, Marks::new));
        static final SavedDataType<Marks> TYPE = new SavedDataType<>(Govnoshevanie2.id("pencil_marks"),
                () -> new Marks(Map.of()), CODEC, DataFixTypes.LEVEL);
        final Map<String, List<MapBanner>> maps;

        Marks(Map<String, List<MapBanner>> maps) {
            this.maps = new HashMap<>(maps);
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
        List<MapBanner> existing = saved.maps.getOrDefault(id.key(), List.of());
        MapBanner marker = new MapBanner(position, color, Optional.of(label));
        int replace = -1;
        for (int i = 0; i < existing.size(); i++) {
            if (existing.get(i).pos().equals(position)) { replace = i; break; }
        }
        if (replace >= 0 && marker.equals(existing.get(replace))) return InteractionResult.SUCCESS;
        if (replace < 0 && (existing.size() >= MapItemSavedData.TRACKED_DECORATION_LIMIT
                || data.isTrackedCountOverLimit(MapItemSavedData.TRACKED_DECORATION_LIMIT))) {
            return failure(player, "full_map");
        }
        List<MapBanner> updated = new ArrayList<>(existing);
        if (replace < 0) updated.add(marker); else updated.set(replace, marker);
        saved.maps.put(id.key(), List.copyOf(updated));
        saved.setDirty();
        add(data, player.level(), marker);
        return InteractionResult.SUCCESS;
    }

    /** Called on native map lookup. A loaded map restores its marks only once, not every tick. */
    public static void restore(MapId id, Level level, MapItemSavedData data) {
        if (id == null || data == null || !(level instanceof ServerLevel serverLevel)) return;
        MapAccess access = (MapAccess) data;
        if (access.gv2$pencilMarksLoaded()) return;
        access.gv2$pencilMarksLoaded(true);
        for (MapBanner marker : storage(serverLevel).maps.getOrDefault(id.key(), List.of())) add(data, level, marker);
    }

    /** Native cartography gives scaled/locked maps a fresh ID; carry their persistent marks too. */
    public static void copy(ServerLevel level, MapId original, MapId result) {
        if (original == null || result == null || original.equals(result)) return;
        Marks saved = storage(level);
        List<MapBanner> markers = saved.maps.get(original.key());
        if (markers == null || markers.isEmpty()) return;
        MapItemSavedData data = MapItem.getSavedData(result, level);
        saved.maps.put(result.key(), markers);
        saved.setDirty();
        if (data != null) for (MapBanner marker : markers) add(data, level, marker);
    }

    private static void add(MapItemSavedData data, Level level, MapBanner marker) {
        ((MapAccess) data).gv2$addPencilDecoration(marker.getDecoration(), level,
                "gv2-pencil-" + marker.pos().getX() + ":" + marker.pos().getZ(),
                marker.pos().getX(), marker.pos().getZ(), 180, marker.name().orElse(null));
    }

    private static InteractionResult failure(ServerPlayer player, String reason) {
        player.sendSystemMessage(Component.translatable("text.govnoshevanie2.pencil." + reason), true);
        return InteractionResult.FAIL;
    }
}
