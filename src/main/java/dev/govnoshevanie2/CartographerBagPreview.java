package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.EntityElement;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Complete spatial overview with at most sixteen client-only frames, regardless of collection size. */
final class CartographerBagPreview implements AutoCloseable {
    private static final int MAX_TILES = 4;
    private final ServerPlayer player;
    private final ServerLevel level;
    private final UUID bag;
    private final Vec3 origin;
    private final Direction facing, right;
    private final BlockPos center;
    private final int columns, rows, minX, minZ;
    private final double reduction;
    private final Long2ObjectOpenHashMap<CartographerBags.StoredMap> sources;
    private final Int2ObjectLinkedOpenHashMap<MapItemSavedData> rasters = new Int2ObjectLinkedOpenHashMap<>();
    private final ElementHolder holder = new ElementHolder();
    private int tile;
    private int pixel;
    private byte[] colors = new byte[128 * 128];
    private CartographerBags.StoredMap previous;
    private MapItemSavedData raster;
    private final IntOpenHashSet markedSources = new IntOpenHashSet();
    private final java.util.ArrayList<MapDecoration> decorations = new java.util.ArrayList<>();
    private boolean watching;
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
        return new CartographerBagPreview(player, bag, sources, minX, minZ, maxX, maxZ);
    }

    private CartographerBagPreview(ServerPlayer player, UUID bag, Long2ObjectOpenHashMap<CartographerBags.StoredMap> sources,
                                    int minX, int minZ, int maxX, int maxZ) {
        this.player = player; this.level = player.level(); this.bag = bag;
        this.sources = sources; this.minX = minX; this.minZ = minZ;
        origin = player.position();
        facing = player.getDirection().getOpposite(); right = facing.getCounterClockWise();
        int width = maxX - minX + 1, height = maxZ - minZ + 1;
        reduction = Math.max(1, Math.max(width, height) / (double) MAX_TILES);
        columns = Math.max(1, (int) Math.ceil(width / reduction));
        rows = Math.max(1, (int) Math.ceil(height / reduction));
        Vec3 ahead = player.getEyePosition().add(player.getLookAngle().scale(5));
        center = BlockPos.containing(ahead.x, Math.max(ahead.y, player.getY() + rows / 2.0), ahead.z);
        new ManualAttachment(holder, level, () -> Vec3.atCenterOf(center));
    }

    boolean tick() {
        if (closed || player.isRemoved() || !player.isAlive() || player.level() != level || player.position().distanceToSqr(origin) > 64
                || !CartographerBags.id(CartographerBags.held(player)).filter(bag::equals).isPresent()) return false;
        if (tile < columns * rows) buildTile(); // Bounded pixels, source-map reads, and native frames per tick.
        return true;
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
        // Reserved client-local IDs are valid native map IDs; no world map data or entities are created.
        MapId id = new MapId(Integer.MAX_VALUE - 32 + tile);
        player.connection.send(new ClientboundMapItemDataPacket(id, (byte) 0, true, List.copyOf(decorations),
                new MapItemSavedData.MapPatch(0, 0, 128, 128, colors)));
        BlockPos position = center.relative(right, tileX - (columns - 1) / 2).below(tileY - (rows - 1) / 2);
        ItemFrame frame = new ItemFrame(level, position, facing);
        frame.setInvisible(true); frame.setSilent(true); frame.setNoGravity(true);
        ItemStack image = new ItemStack(Items.FILLED_MAP); image.set(DataComponents.MAP_ID, id);
        frame.setItem(image, false);
        var element = new EntityElement<>(frame, level);
        element.setOverridePos(frame.position());
        holder.addElement(element);
        if (!watching) { holder.startWatching(player); watching = true; }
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
    @Override public void close() { if (closed) return; closed = true; holder.destroy(); sources.clear(); rasters.clear(); markedSources.clear(); decorations.clear(); colors = null; previous = null; raster = null; }
}
