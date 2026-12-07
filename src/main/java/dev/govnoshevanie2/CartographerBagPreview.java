package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment;
import eu.pb4.polymer.virtualentity.api.elements.EntityElement;
import eu.pb4.polymer.virtualentity.api.elements.VirtualElement;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;
import java.util.UUID;

/** Shared full-resolution overview with native-position virtual frames per stored map cell. */
final class CartographerBagPreview implements AutoCloseable {
    private static final IntArrayList FREE_MAP_IDS = new IntArrayList();
    private static final IntOpenHashSet ACTIVE_MAP_IDS = new IntOpenHashSet();
    private static int nextMapId = Integer.MAX_VALUE - 32;
    private record TileSource(int mapId, int cellX, int cellZ) {}
    private final ServerPlayer player;
    private final ServerLevel level;
    private final UUID bag;
    private final Vec3 origin;
    private final Direction facing, right, down;
    private final BlockPos center;
    private final int scale;
    private final int gridOriginX, gridOriginZ;
    private final java.util.ArrayList<TileSource> tileSources;
    private final Long2IntOpenHashMap cellToTile = new Long2IntOpenHashMap();
    private final IntArrayList projectionMapIds = new IntArrayList();
    private final java.util.ArrayList<ClientboundMapItemDataPacket> images = new java.util.ArrayList<>();
    private final java.util.ArrayList<List<MapDecoration>> tileDecorations = new java.util.ArrayList<>();
    private final Int2ObjectOpenHashMap<IntOpenHashSet> sourceTiles = new Int2ObjectOpenHashMap<>();
    private PlayerMarker playerMarker;
    private record PlayerMarker(int tile, byte x, byte y, byte rotation) {}
    private final ElementHolder holder = new ElementHolder() {
        @Override
        protected void startWatchingExtraPackets(ServerGamePacketListenerImpl viewer,
                java.util.function.Consumer<Packet<ClientGamePacketListener>> consumer) {
            for (var image : images) consumer.accept(image);
            ServerPlayer player = viewer.player;
            List<SurveillanceCameras.Link> links = SurveillanceCameras.visibleLinks(player);
            var sourceData = sourceDataCache();
            for (int index = 0; index < images.size(); index++)
                consumer.accept(personalizedPacket(index, player, links, sourceData.get(tileSources.get(index).mapId())));
        }
    };
    private int tile;
    private boolean closed;

    static CartographerBagPreview create(ServerPlayer player, UUID bag, int scale, CartographerBags.Storage storage) {
        var sources = new Long2ObjectOpenHashMap<CartographerBags.StoredMap>();
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (var entry : storage.index().entrySet()) {
            var cell = entry.getKey();
            if (cell.scale() != scale || !cell.dimension().equals(player.level().dimension())) continue;
            sources.put(key(cell.x(), cell.z()), entry.getValue().getFirst());
            minX = Math.min(minX, cell.x()); maxX = Math.max(maxX, cell.x());
            minZ = Math.min(minZ, cell.z()); maxZ = Math.max(maxZ, cell.z());
        }
        if (sources.isEmpty()) return null;
        var tiles = new java.util.ArrayList<TileSource>(sources.size());
        for (var entry : sources.long2ObjectEntrySet()) {
            MapId sourceId = entry.getValue().stack().get(DataComponents.MAP_ID);
            if (sourceId == null) continue;
            var cell = entry.getValue().cell();
            tiles.add(new TileSource(sourceId.id(), cell.x(), cell.z()));
        }
        if (tiles.isEmpty()) return null;
        tiles.sort(java.util.Comparator.comparingInt(TileSource::cellZ).thenComparingInt(TileSource::cellX));
        var position = player.chunkPosition();
        var chunk = player.level().getChunkSource().getChunkNow(position.x(), position.z());
        if (chunk == null) return null;
        var focus = storage.at(player, scale).cell();
        return new CartographerBagPreview(player, bag, scale, tiles, focus, minX, minZ, maxX, maxZ, chunk);
    }

    private CartographerBagPreview(ServerPlayer player, UUID bag, int scale, List<TileSource> tiles,
                                    CartographerBags.Cell focus, int minX, int minZ, int maxX, int maxZ, LevelChunk chunk) {
        this.player = player; this.level = player.level(); this.bag = bag;
        this.tileSources = new java.util.ArrayList<>(tiles);
        cellToTile.defaultReturnValue(-1);
        for (int index = 0; index < tiles.size(); index++) {
            TileSource source = tiles.get(index);
            cellToTile.put(key(source.cellX(), source.cellZ()), index);
            sourceTiles.computeIfAbsent(source.mapId(), ignored -> new IntOpenHashSet()).add(index);
        }
        this.scale = scale;
        gridOriginX = focus.x();
        gridOriginZ = focus.z();
        origin = player.position();
        int width = maxX - minX + 1, height = maxZ - minZ + 1;
        // Keep the legacy air-fallback anchor height; image pixels and grid cells are never scaled.
        double legacyFit = Math.max(1, Math.max(width, height) / 4.0);
        int legacyRows = Math.max(1, (int) Math.ceil(height / legacyFit));
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 fallbackAhead = eye.add(look.scale(5));
        double rayLength = LoadedRay.loadedDistance(level, eye, look, 5);
        Vec3 rayEnd = eye.add(look.scale(rayLength));
        BlockHitResult hit = level.clip(new ClipContext(eye, rayEnd, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            facing = hit.getDirection();
            center = hit.getBlockPos().relative(facing);
        } else {
            facing = player.getXRot() >= 80 ? Direction.UP : player.getXRot() <= -80 ? Direction.DOWN
                    : player.getDirection().getOpposite();
            if (facing.getAxis().isVertical()) {
                center = facing == Direction.UP ? player.blockPosition() : BlockPos.containing(fallbackAhead);
            } else {
                center = BlockPos.containing(fallbackAhead.x, Math.max(fallbackAhead.y, player.getY() + legacyRows / 2.0),
                        fallbackAhead.z);
            }
        }
        right = facing.getAxis().isVertical() ? Direction.EAST : facing.getCounterClockWise();
        down = facing == Direction.UP ? Direction.SOUTH : facing == Direction.DOWN ? Direction.NORTH : Direction.DOWN;
        var attachment = new ChunkAttachment(holder, chunk, Vec3.atCenterOf(center), false);
        attachment.updateCurrentlyTracking(holder.getWatchingPlayers());
        watch(player);
    }

    /** Also used for the owner's view before their chunk-tracking notification arrives. */
    void watch(ServerPlayer viewer) { holder.startWatching(viewer); }

    boolean tick() {
        if (closed || player.isRemoved() || !player.isAlive() || player.level() != level || player.position().distanceToSqr(origin) > 40 * 40
                || !CartographerBags.carries(player, bag)) return false;
        for (int reads = 0; reads < 4 && tile < tileSources.size(); reads++) buildTile();
        updatePlayerMarker();
        if (level.getGameTime() % 10 == 0) refreshTrackingArrows();
        return true;
    }

    /** These packets are sent separately to each watcher; target pointers never enter shared map data. */
    private void refreshTrackingArrows() {
        var sourceData = sourceDataCache();
        for (ServerGamePacketListenerImpl connection : holder.getWatchingPlayers()) {
            ServerPlayer viewer = connection.player;
            if (viewer.level() != level) continue;
            List<SurveillanceCameras.Link> links = SurveillanceCameras.visibleLinks(viewer);
            for (int index = 0; index < images.size(); index++)
                viewer.connection.send(personalizedPacket(index, viewer, links,
                        sourceData.get(tileSources.get(index).mapId())));
        }
    }

    private java.util.Map<Integer, MapItemSavedData> sourceDataCache() {
        var result = new java.util.HashMap<Integer, MapItemSavedData>();
        for (TileSource source : tileSources) {
            if (result.containsKey(source.mapId())) continue;
            MapItemSavedData data = MapItem.getSavedData(new MapId(source.mapId()), level);
            if (data != null) result.put(source.mapId(), data);
        }
        return result;
    }

    private ClientboundMapItemDataPacket personalizedPacket(int index, ServerPlayer viewer,
            List<SurveillanceCameras.Link> links, MapItemSavedData sourceData) {
        var decorations = new java.util.ArrayList<>(tileDecorations.get(index));
        if (playerMarker != null && playerMarker.tile() == index)
            decorations.add(new MapDecoration(MapDecorationTypes.FRAME, playerMarker.x(), playerMarker.y(),
                    playerMarker.rotation(), java.util.Optional.empty()));
        if (sourceData != null && viewer.level() == level)
            decorations.addAll(TrackingMapArrows.arrows(sourceData, links,
                    Math.max(0, MapItemSavedData.TRACKED_DECORATION_LIMIT - decorations.size())));
        var image = images.get(index);
        return new ClientboundMapItemDataPacket(image.mapId(), (byte) 0, true, decorations, null);
    }

    /** Decorations exist only in the projection's disposable map IDs, never in saved maps. */
    private void updatePlayerMarker() {
        PlayerMarker next = null;
        int width = 128 << scale;
        int cellX = (int) Math.floor((player.getX() + 64) / width);
        int cellZ = (int) Math.floor((player.getZ() + 64) / width);
        int target = cellToTile.get(key(cellX, cellZ));
        if (target >= 0 && target < images.size()) {
            double x = (player.getX() + 64) / (1 << scale) - cellX * 128.0;
            double y = (player.getZ() + 64) / (1 << scale) - cellZ * 128.0;
            if (x >= 0 && x < 128 && y >= 0 && y < 128) {
                next = new PlayerMarker(target, markerCoordinate(x), markerCoordinate(y),
                        (byte) (Math.floorMod(Math.round(player.getYRot() / 22.5f), 16)));
            }
        }
        if (java.util.Objects.equals(next, playerMarker)) return;
        PlayerMarker old = playerMarker;
        playerMarker = next;
        if (old != null) sendDecorations(old.tile());
        if (next != null && (old == null || next.tile() != old.tile())) sendDecorations(next.tile());
    }

    private void sendDecorations(int index) {
        var markers = new java.util.ArrayList<>(tileDecorations.get(index));
        if (playerMarker != null && playerMarker.tile() == index) {
            // Native green frame pointer is visible on item frames and supports all 16 rotations.
            markers.add(new MapDecoration(MapDecorationTypes.FRAME, playerMarker.x(), playerMarker.y(),
                    playerMarker.rotation(), java.util.Optional.empty()));
        }
        var image = images.get(index);
        images.set(index, new ClientboundMapItemDataPacket(image.mapId(), (byte) 0, true, markers, image.colorPatch().orElse(null)));
        TileSource source = tileSources.get(index);
        MapItemSavedData sourceData = MapItem.getSavedData(new MapId(source.mapId()), level);
        for (ServerGamePacketListenerImpl connection : holder.getWatchingPlayers()) {
            ServerPlayer viewer = connection.player;
            if (viewer.level() != level) continue;
            List<SurveillanceCameras.Link> links = SurveillanceCameras.visibleLinks(viewer);
            viewer.connection.send(personalizedPacket(index, viewer, links, sourceData));
        }
    }

    private void buildTile() {
        TileSource source = tileSources.get(tile);
        MapItemSavedData raster = MapItem.getSavedData(new MapId(source.mapId()), level);
        byte[] colors = raster == null ? new byte[128 * 128] : raster.colors.clone();
        List<MapDecoration> projectedDecorations = projectDecorations(raster);
        int projectionId = acquireMapId(level);
        projectionMapIds.add(projectionId);
        MapId id = new MapId(projectionId);
        var imagePacket = new ClientboundMapItemDataPacket(id, (byte) 0, true, projectedDecorations,
                new MapItemSavedData.MapPatch(0, 0, 128, 128, colors));
        images.add(imagePacket);
        tileDecorations.add(projectedDecorations);
        holder.sendPacket(imagePacket);
        BlockPos position = center.relative(right, source.cellX() - gridOriginX)
                .relative(down, source.cellZ() - gridOriginZ);
        ItemFrame frame = new ItemFrame(level, position, facing);
        frame.setInvisible(true); frame.setSilent(true); frame.setNoGravity(true);
        frame.setPermanentlyInvulnerable(true);
        ItemStack image = new ItemStack(Items.FILLED_MAP); image.set(DataComponents.MAP_ID, id);
        frame.setItem(image, false);
        Vec3 framePosition = frame.position();
        int frameTile = tile;
        var element = new EntityElement<>(frame, level, new VirtualElement.InteractionHandler() {
            @Override
            public void interact(ServerPlayer viewer, net.minecraft.world.InteractionHand hand, Vec3 relativeHit,
                                 boolean secondary) {
                if (closed || !CartographerBags.isCurrentPreview(player, CartographerBagPreview.this)
                        || relativeHit == null) return;
                Vec3 worldHit = framePosition.add(relativeHit);
                int[] previewPixel = PencilItem.mapPixel(frame.getDirection(), frame.getRotation(), framePosition, worldHit);
                if (previewPixel == null) return;
                interactAtPixel(viewer, frameTile, previewPixel[0], previewPixel[1], hand,
                        secondary || viewer.isShiftKeyDown());
            }
        });
        element.setOverridePos(framePosition);
        holder.addElement(element);
        holder.tick();
        tile++;
    }

    /** Routes one disposable projection pixel back to its source map pixel. */
    net.minecraft.world.InteractionResult interactAtPixel(ServerPlayer viewer, int tileIndex, int pixelX, int pixelY,
                                                           net.minecraft.world.InteractionHand hand, boolean remove) {
        if (closed || !CartographerBags.isCurrentPreview(player, this) || viewer.level() != level
                || tileIndex < 0 || tileIndex >= images.size() || pixelX < 0 || pixelX >= 128 || pixelY < 0 || pixelY >= 128)
            return net.minecraft.world.InteractionResult.PASS;
        int sourceMapId = tileSources.get(tileIndex).mapId();
        ItemStack sourceMap = new ItemStack(Items.FILLED_MAP);
        sourceMap.set(DataComponents.MAP_ID, new MapId(sourceMapId));
        return PencilItem.useMapPixel(viewer, hand, sourceMap, pixelX, pixelY, remove);
    }

    private List<MapDecoration> projectDecorations(MapItemSavedData data) {
        var result = new java.util.ArrayList<MapDecoration>();
        if (data == null) return List.of();
        for (MapDecoration marker : data.getDecorations()) {
            if (!marker.renderOnFrame() || result.size() >= MapItemSavedData.TRACKED_DECORATION_LIMIT - 1) continue;
            result.add(new MapDecoration(marker.type(), marker.x(), marker.y(), marker.rot(), marker.name()));
        }
        return List.copyOf(result);
    }

    /** Refreshes only tiles containing the changed source map; no per-tick map scan. */
    void sourceMarksChanged(int sourceMapId) {
        if (closed) return;
        IntOpenHashSet affected = sourceTiles.get(sourceMapId);
        if (affected == null) return;
        MapItemSavedData data = MapItem.getSavedData(new MapId(sourceMapId), level);
        List<MapDecoration> decorations = projectDecorations(data);
        for (int tileIndex : affected) {
            if (tileIndex >= images.size()) continue;
            tileDecorations.set(tileIndex, decorations);
            sendDecorations(tileIndex);
        }
    }

    private static byte markerCoordinate(double pixel) { return (byte) Math.clamp(Math.round((pixel - 64) * 2), -128, 127); }
    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xFFFFFFFFL); }

    private static synchronized int acquireMapId(ServerLevel level) {
        while (true) {
            int candidate;
            if (!FREE_MAP_IDS.isEmpty()) candidate = FREE_MAP_IDS.removeInt(FREE_MAP_IDS.size() - 1);
            else {
                if (nextMapId < 1_000_000_000) nextMapId = Integer.MAX_VALUE - 32;
                candidate = nextMapId--;
            }
            if (candidate > 0 && !ACTIVE_MAP_IDS.contains(candidate)
                    && MapItem.getSavedData(new MapId(candidate), level) == null
                    && ACTIVE_MAP_IDS.add(candidate)) return candidate;
        }
    }

    private static synchronized void releaseMapId(int mapId) {
        if (ACTIVE_MAP_IDS.remove(mapId)) FREE_MAP_IDS.add(mapId);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        holder.destroy();
        for (int mapId : projectionMapIds) releaseMapId(mapId);
        projectionMapIds.clear();
        images.clear(); tileSources.clear(); tileDecorations.clear(); sourceTiles.clear(); cellToTile.clear();
        playerMarker = null;
    }
}
