package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Sends transient tracking pointers only to the player whose cards authorize them. */
public final class TrackingMapArrows {
    private record ViewerState(net.minecraft.resources.ResourceKey<Level> dimension, Set<Integer> maps) {}
    private static final Map<UUID, ViewerState> LAST_SENT = new HashMap<>();

    private TrackingMapArrows() {}

    static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(TrackingMapArrows::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> LAST_SENT.clear());
    }

    private static void tick(MinecraftServer server) {
        if (server.getTickCount() % 10 != 0) return;
        Set<UUID> online = new HashSet<>();
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            online.add(viewer.getUUID());
            updateMaps(viewer);
        }
        LAST_SENT.keySet().removeIf(id -> !online.contains(id));
    }

    static void updateMaps(ServerPlayer viewer) {
        var dimension = viewer.level().dimension();
        ViewerState previous = LAST_SENT.get(viewer.getUUID());
        Set<Integer> sent = new HashSet<>();
        var targets = SurveillanceCameras.visibleLinks(viewer);
        Map<Integer, MapItemSavedData> maps = new HashMap<>();
        if (!targets.isEmpty()) {
            var inventory = viewer.getInventory();
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                var stack = inventory.getItem(slot);
                if (!stack.is(Items.FILLED_MAP)) continue;
                MapId id = stack.get(DataComponents.MAP_ID);
                if (id == null) continue;
                MapItemSavedData data = MapItem.getSavedData(id, viewer.level());
                if (data != null) maps.putIfAbsent(id.id(), data);
            }
            for (CartographerBags.StoredMap stored : CartographerBags.visibleMaps(viewer, targets)) {
                if (!stored.dimension().equals(dimension)) continue;
                MapId id = stored.stack().get(DataComponents.MAP_ID);
                if (id == null) continue;
                MapItemSavedData data = MapItem.getSavedData(id, viewer.level());
                if (data != null) maps.putIfAbsent(id.id(), data);
            }
        }
        for (var entry : maps.entrySet()) {
            int mapId = entry.getKey();
            MapItemSavedData data = entry.getValue();
            var base = copyDecorations(data);
            List<MapDecoration> arrows = arrows(data, targets,
                    Math.max(0, MapItemSavedData.TRACKED_DECORATION_LIMIT - base.size()));
            var decorations = withArrows(base, arrows);
            boolean hadArrows = previous != null && previous.dimension().equals(dimension)
                    && previous.maps().contains(mapId);
            if (arrows.isEmpty() && !hadArrows) continue;
            viewer.connection.send(new ClientboundMapItemDataPacket(new MapId(mapId), (byte) data.scale,
                    data.locked, decorations, null));
            if (!arrows.isEmpty()) sent.add(mapId);
        }
        if (previous != null) {
            var oldLevel = viewer.level().getServer().getLevel(previous.dimension());
            for (int mapId : previous.maps()) {
                if (previous.dimension().equals(dimension) && maps.containsKey(mapId)) continue;
                if (oldLevel == null) continue;
                MapItemSavedData oldData = MapItem.getSavedData(new MapId(mapId), oldLevel);
                if (oldData == null) continue;
                viewer.connection.send(new ClientboundMapItemDataPacket(new MapId(mapId), (byte) oldData.scale,
                        oldData.locked, copyDecorations(oldData), null));
            }
        }
        LAST_SENT.put(viewer.getUUID(), new ViewerState(dimension, sent));
    }

    public static ClientboundMapItemDataPacket decoratePacket(ServerPlayer viewer, MapItemSavedData map,
                                                        ClientboundMapItemDataPacket packet) {
        if (packet == null) return null;
        List<SurveillanceCameras.Link> links = SurveillanceCameras.visibleLinks(viewer);
        var base = packet.decorations().orElseGet(() -> copyDecorations(map));
        List<MapDecoration> arrows = arrows(map, links,
                Math.max(0, MapItemSavedData.TRACKED_DECORATION_LIMIT - base.size()));
        if (arrows.isEmpty()) return packet;
        var decorations = withArrows(base, arrows);
        return new ClientboundMapItemDataPacket(packet.mapId(), packet.scale(), packet.locked(), decorations,
                packet.colorPatch().orElse(null));
    }

    static List<MapDecoration> overlay(MapItemSavedData map, List<MapDecoration> base,
                                        List<SurveillanceCameras.Link> links) {
        return withArrows(base, arrows(map, links,
                Math.max(0, MapItemSavedData.TRACKED_DECORATION_LIMIT - base.size())));
    }

    private static List<MapDecoration> withArrows(List<MapDecoration> base, List<MapDecoration> arrows) {
        var decorations = new ArrayList<>(base);
        for (MapDecoration arrow : arrows) if (!decorations.contains(arrow)) decorations.add(arrow);
        return decorations;
    }

    private static List<MapDecoration> copyDecorations(MapItemSavedData data) {
        var result = new ArrayList<MapDecoration>();
        data.getDecorations().forEach(result::add);
        return result;
    }

    static List<MapDecoration> arrows(MapItemSavedData map, List<SurveillanceCameras.Link> links) {
        return arrows(map, links, MapItemSavedData.TRACKED_DECORATION_LIMIT);
    }

    static List<MapDecoration> arrows(MapItemSavedData map, List<SurveillanceCameras.Link> links, int limit) {
        if (links.isEmpty()) return List.of();
        if (limit <= 0) return List.of();
        int step = 1 << map.scale;
        var result = new ArrayList<MapDecoration>();
        for (SurveillanceCameras.Link link : links) {
            if (result.size() >= limit) break;
            double x, z;
            var loaded = SurveillanceCameras.loadedTarget(link);
            if (loaded != null) {
                if (!loaded.level().dimension().equals(map.dimension)) continue;
                x = loaded.getX(); z = loaded.getZ();
            } else {
                if (!link.position().dimension().equals(map.dimension)) continue;
                x = link.position().pos().getX() + 0.5;
                z = link.position().pos().getZ() + 0.5;
            }
            double pixelX = (x - map.centerX) / step + 64.0;
            double pixelY = (z - map.centerZ) / step + 64.0;
            if (pixelX < 0 || pixelX >= 128 || pixelY < 0 || pixelY >= 128) continue;
            byte mapX = coordinate(pixelX), mapY = coordinate(pixelY);
            float yaw = loaded == null ? link.yaw() : loaded.getYRot();
            byte rotation = (byte) Math.floorMod(Math.round(yaw / 22.5f), 16);
            result.add(new MapDecoration(MapDecorationTypes.FRAME, mapX, mapY, rotation, java.util.Optional.empty()));
        }
        return result;
    }

    private static byte coordinate(double pixel) {
        return (byte) Math.clamp(Math.round((pixel - 64.0) * 2.0), -128, 127);
    }
}
