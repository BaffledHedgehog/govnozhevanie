package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment;
import eu.pb4.polymer.virtualentity.api.elements.EntityElement;
import eu.pb4.polymer.virtualentity.api.elements.VirtualElement;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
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
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;

import java.util.List;
import java.util.UUID;

/** Shared spatial overview with at most sixteen read-only virtual frames per projection. */
final class CartographerBagPreview implements AutoCloseable {
    private static final int MAX_TILES = 4;
    private static final IntArrayList FREE_MAP_BLOCKS = new IntArrayList();
    private static int nextMapBlock = Integer.MAX_VALUE - 32;
    private final ServerPlayer player;
    private final ServerLevel level;
    private final UUID bag;
    private final Vec3 origin;
    private final Direction facing, right, down;
    private final BlockPos center;
    private final int columns, rows, minX, minZ, scale;
    private final double reduction;
    private final Long2ObjectOpenHashMap<CartographerBags.StoredMap> sources;
    private final Int2ObjectLinkedOpenHashMap<MapItemSavedData> rasters = new Int2ObjectLinkedOpenHashMap<>();
    private final int mapBlock = acquireMapBlock();
    private final java.util.ArrayList<ClientboundMapItemDataPacket> images = new java.util.ArrayList<>(MAX_TILES * MAX_TILES);
    private final java.util.ArrayList<List<MapDecoration>> tileDecorations = new java.util.ArrayList<>();
    private final LongOpenHashSet mappedCells;
    private PlayerMarker playerMarker;
    private record PlayerMarker(int tile, byte x, byte y, byte rotation) {}
    private final ElementHolder holder = new ElementHolder() {
        @Override
        protected void startWatchingExtraPackets(ServerGamePacketListenerImpl viewer,
                java.util.function.Consumer<Packet<ClientGamePacketListener>> consumer) {
            for (var image : images) consumer.accept(image);
        }
    };
    private int tile;
    private int pixel;
    private byte[] colors = new byte[128 * 128];
    private CartographerBags.StoredMap previous;
    private MapItemSavedData raster;
    private final IntOpenHashSet markedSources = new IntOpenHashSet();
    private final java.util.ArrayList<MapDecoration> decorations = new java.util.ArrayList<>();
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
        var position = player.chunkPosition();
        var chunk = player.level().getChunkSource().getChunkNow(position.x(), position.z());
        if (chunk == null) return null;
        return new CartographerBagPreview(player, bag, scale, sources, minX, minZ, maxX, maxZ, chunk);
    }

    private CartographerBagPreview(ServerPlayer player, UUID bag, int scale, Long2ObjectOpenHashMap<CartographerBags.StoredMap> sources,
                                    int minX, int minZ, int maxX, int maxZ, LevelChunk chunk) {
        this.player = player; this.level = player.level(); this.bag = bag;
        this.sources = sources; this.minX = minX; this.minZ = minZ;
        this.scale = scale;
        mappedCells = new LongOpenHashSet(sources.keySet());
        origin = player.position();
        facing = player.getXRot() >= 80 ? Direction.UP : player.getXRot() <= -80 ? Direction.DOWN
                : player.getDirection().getOpposite();
        right = facing.getAxis().isVertical() ? Direction.EAST : facing.getCounterClockWise();
        down = facing == Direction.UP ? Direction.SOUTH : facing == Direction.DOWN ? Direction.NORTH : Direction.DOWN;
        int width = maxX - minX + 1, height = maxZ - minZ + 1;
        reduction = Math.max(1, Math.max(width, height) / (double) MAX_TILES);
        columns = Math.max(1, (int) Math.ceil(width / reduction));
        rows = Math.max(1, (int) Math.ceil(height / reduction));
        Vec3 ahead = player.getEyePosition().add(player.getLookAngle().scale(5));
        if (facing.getAxis().isVertical()) {
            var hit = level.clip(new ClipContext(player.getEyePosition(), ahead, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player));
            center = hit.getType() == HitResult.Type.BLOCK && hit.getDirection() == facing
                    ? hit.getBlockPos().relative(facing)
                    : facing == Direction.UP ? player.blockPosition() : BlockPos.containing(ahead);
        } else {
            center = BlockPos.containing(ahead.x, Math.max(ahead.y, player.getY() + rows / 2.0), ahead.z);
        }
        var attachment = new ChunkAttachment(holder, chunk, Vec3.atCenterOf(center), false);
        attachment.updateCurrentlyTracking(holder.getWatchingPlayers());
        watch(player);
    }

    /** Also used for the owner's view before their chunk-tracking notification arrives. */
    void watch(ServerPlayer viewer) { holder.startWatching(viewer); }

    boolean tick() {
        if (closed || player.isRemoved() || !player.isAlive() || player.level() != level || player.position().distanceToSqr(origin) > 64
                || !CartographerBags.id(CartographerBags.held(player)).filter(bag::equals).isPresent()) return false;
        if (tile < columns * rows) buildTile(); // Bounded pixels, source-map reads, and native frames per tick.
        updatePlayerMarker();
        return true;
    }

    /** Decorations exist only in the projection's disposable map IDs, never in saved maps. */
    private void updatePlayerMarker() {
        PlayerMarker next = null;
        int width = 128 << scale;
        int cellX = (int) Math.floor((player.getX() + 64) / width);
        int cellZ = (int) Math.floor((player.getZ() + 64) / width);
        if (mappedCells.contains(key(cellX, cellZ))) {
            double x = ((player.getX() + 64) / (1 << scale) - minX * 128.0) / reduction;
            double y = ((player.getZ() + 64) / (1 << scale) - minZ * 128.0) / reduction;
            int tx = (int) Math.floor(x / 128), ty = (int) Math.floor(y / 128);
            if (tx >= 0 && tx < columns && ty >= 0 && ty < rows) {
                int target = ty * columns + tx;
                if (target < images.size()) next = new PlayerMarker(target,
                        markerCoordinate(x - tx * 128), markerCoordinate(y - ty * 128),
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
        holder.sendPacket(new ClientboundMapItemDataPacket(image.mapId(), (byte) 0, true, markers, null));
    }

    private void buildTile() {
        int tileX = tile % columns, tileY = tile / columns, reads = 0;
        for (; pixel < colors.length; pixel++) {
            int y = pixel >> 7, x = pixel & 127;
            double sourceY = (tileY * 128 + y + .5) * reduction;
            int cellZ = minZ + (int) Math.floor(sourceY / 128);
            int pixelY = (int) Math.floor(sourceY) & 127;
            double sourceX = (tileX * 128 + x + .5) * reduction;
            int cellX = minX + (int) Math.floor(sourceX / 128);
            var source = sources.get(key(cellX, cellZ));
            if (source != previous) {
                MapItemSavedData next = null;
                if (source != null) {
                    MapId id = source.stack().get(DataComponents.MAP_ID);
                    if (id != null) {
                        if (!rasters.containsKey(id.id())) {
                            if (reads >= 4) return;
                            reads++;
                            rasters.putAndMoveToFirst(id.id(), MapItem.getSavedData(id, level));
                            if (rasters.size() > 32) rasters.removeLast();
                        }
                        next = rasters.getAndMoveToFirst(id.id());
                    }
                }
                previous = source;
                raster = next;
                if (source != null && raster != null) {
                    MapId id = source.stack().get(DataComponents.MAP_ID);
                    if (id != null && markedSources.add(id.id())) addDecorations(source, raster, tileX, tileY);
                }
            }
            if (raster != null) colors[y * 128 + x] = raster.colors[pixelY * 128 + ((int) Math.floor(sourceX) & 127)];
        }
        // Active projections use disjoint IDs; freed blocks are reused to bound client map caches.
        MapId id = new MapId(mapBlock + tile);
        var imagePacket = new ClientboundMapItemDataPacket(id, (byte) 0, true, List.copyOf(decorations),
                new MapItemSavedData.MapPatch(0, 0, 128, 128, colors));
        images.add(imagePacket);
        tileDecorations.add(List.copyOf(decorations));
        holder.sendPacket(imagePacket);
        BlockPos position = center.relative(right, tileX - (columns - 1) / 2).relative(down, tileY - (rows - 1) / 2);
        ItemFrame frame = new ItemFrame(level, position, facing);
        frame.setInvisible(true); frame.setSilent(true); frame.setNoGravity(true);
        frame.setPermanentlyInvulnerable(true);
        ItemStack image = new ItemStack(Items.FILLED_MAP); image.set(DataComponents.MAP_ID, id);
        frame.setItem(image, false);
        var element = new EntityElement<>(frame, level, VirtualElement.InteractionHandler.EMPTY);
        element.setOverridePos(frame.position());
        holder.addElement(element);
        holder.tick();
        tile++; pixel = 0;
        previous = null; raster = null;
        markedSources.clear(); decorations.clear();
        colors = tile < columns * rows ? new byte[128 * 128] : null;
        if (colors == null) { rasters.clear(); previous = null; raster = null; sources.clear(); }
    }

    private void addDecorations(CartographerBags.StoredMap source, MapItemSavedData data, int tileX, int tileY) {
        var cell = source.cell();
        for (MapDecoration marker : data.getDecorations()) {
            if (!marker.renderOnFrame() || decorations.size() >= MapItemSavedData.TRACKED_DECORATION_LIMIT) continue;
            double x = ((cell.x() - minX) * 128.0 + 64 + marker.x() * .5) / reduction - tileX * 128;
            double y = ((cell.z() - minZ) * 128.0 + 64 + marker.y() * .5) / reduction - tileY * 128;
            if (x < 0 || x >= 128 || y < 0 || y >= 128) continue;
            decorations.add(new MapDecoration(marker.type(), markerCoordinate(x), markerCoordinate(y), marker.rot(), marker.name()));
        }
    }

    private static byte markerCoordinate(double pixel) { return (byte) Math.clamp(Math.round((pixel - 64) * 2), -128, 127); }
    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xFFFFFFFFL); }
    private static synchronized int acquireMapBlock() {
        if (!FREE_MAP_BLOCKS.isEmpty()) return FREE_MAP_BLOCKS.removeInt(FREE_MAP_BLOCKS.size() - 1);
        int block = nextMapBlock;
        nextMapBlock -= MAX_TILES * MAX_TILES;
        return block;
    }
    private static synchronized void releaseMapBlock(int block) { FREE_MAP_BLOCKS.add(block); }
    @Override public void close() {
        if (closed) return;
        closed = true; holder.destroy(); releaseMapBlock(mapBlock);
        images.clear(); sources.clear(); rasters.clear(); markedSources.clear(); decorations.clear();
        tileDecorations.clear(); mappedCells.clear(); playerMarker = null;
        colors = null; previous = null; raster = null;
    }
}
