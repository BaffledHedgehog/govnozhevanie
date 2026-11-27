package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;

/** Private, outline-only ore volumes. No world entities, block spoofing or chunk loads. */
final class ScopeOres {
    private static final double COS = TelescopeVision.COS;
    private static final int CHUNKS_PER_TICK = 128, SECTIONS_PER_TICK = 4, CHANGES_PER_TICK = 64;
    private final ServerPlayer player;
    private final ElementHolder holder;
    private final Long2ObjectOpenHashMap<Long2ObjectOpenHashMap<Marker>> chunks = new Long2ObjectOpenHashMap<>();
    private final LongArrayList view = new LongArrayList();
    private net.minecraft.server.level.ChunkTrackingView tracking;
    private int cursor;
    private Long2IntOpenHashMap pending;
    private long pendingChunk;
    private float viewRange;

    private record Marker(ItemDisplayElement display, int length) {}

    ScopeOres(ServerPlayer player, ElementHolder holder) { this.player = player; this.holder = holder; }

    void tick() {
        var currentView = player.getChunkTrackingView();
        if (!currentView.equals(tracking)) {
            tracking = currentView;
            view.clear();
            tracking.forEach(pos -> view.add(pos.pack()));
            // Tracking views enumerate from their far corner. Index the viewer's
            // neighbourhood first so nearby ore does not wait behind the entire view.
            int centerX = player.blockPosition().getX() >> 4, centerZ = player.blockPosition().getZ() >> 4;
            view.sort((it.unimi.dsi.fastutil.longs.LongComparator) (a, b) -> Long.compare(
                    chunkDistance(a, centerX, centerZ), chunkDistance(b, centerX, centerZ)));
            cursor = 0;
            // Include the far corners and vertical world extent. The vanilla display
            // distance is 64 * view_range; this follows the actual sent chunk view.
            double horizontal = TelescopeVision.trackingRange(player) * Math.sqrt(2);
            float nextRange = (float)(Math.hypot(horizontal, player.level().getHeight()) / 64 + 1);
            if (viewRange != nextRange) {
                viewRange = nextRange;
                for (var markers : chunks.values()) for (var marker : markers.values()) marker.display.setViewRange(viewRange);
                holder.tick();
            }
            var iterator = chunks.long2ObjectEntrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                if (!tracking.contains(ChunkPos.getX(entry.getLongKey()), ChunkPos.getZ(entry.getLongKey()))) {
                    for (var marker : entry.getValue().values()) holder.removeElement(marker.display);
                    iterator.remove();
                }
            }
            if (pending != null && !tracking.contains(ChunkPos.getX(pendingChunk), ChunkPos.getZ(pendingChunk))) pending = null;
        }
        int changes = CHANGES_PER_TICK, sections = SECTIONS_PER_TICK;
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        for (int visited = 0; visited < Math.min(CHUNKS_PER_TICK, view.size()); visited++) {
            if (pending != null) {
                changes = reconcile(changes);
                if (pending != null || changes == 0) break;
            }
            if (cursor >= view.size()) cursor = 0;
            long key = view.getLong(cursor);
            int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
            var chunk = player.level().getChunkSource().getChunkNow(x, z);
            if (chunk == null || !tracking.contains(x, z) || player.connection.chunkSender.isPending(key)) {
                clearChunk(key);
                continue;
            }
            // A whole vertical chunk fits in this conservative sphere. It can only
            // reject chunks outside the lens; it never imposes a distance cutoff.
            double cy = (chunk.getMinY() + chunk.getMaxY()) * .5;
            double radius = Math.hypot(12, chunk.getHeight() * .5);
            if (!inCone(eye, look, x * 16 + 8, cy, z * 16 + 8, radius)) {
                clearChunk(key);
                continue;
            }
            var index = OreIndex.get(chunk);
            sections -= index.advance(chunk, sections);
            if (!index.ready(chunk)) break;
            if (index.positions.isEmpty()) { clearChunk(key); continue; }
            pendingChunk = key;
            pending = runs(index.positions, eye, look);
            cursor++;
        }
        if (pending != null) reconcile(changes);
    }

    private static long chunkDistance(long key, int x, int z) {
        long dx = (long) ChunkPos.getX(key) - x, dz = (long) ChunkPos.getZ(key) - z;
        return dx * dx + dz * dz;
    }

    private void clearChunk(long key) {
        // Most tracked chunks contain no ore. Do not allocate maps or empty projections for them.
        if (chunks.containsKey(key)) { pendingChunk = key; pending = new Long2IntOpenHashMap(); }
        cursor++;
    }

    /** Exact contiguous X runs reduce entity count without highlighting surrounding rock. */
    static Long2IntOpenHashMap runs(LongOpenHashSet positions, Vec3 eye, Vec3 look) {
        var selected = new LongOpenHashSet();
        for (long packed : positions) {
            var pos = BlockPos.of(packed);
            if (inCone(eye, look, pos.getX()+.5, pos.getY()+.5, pos.getZ()+.5, .9)) selected.add(packed);
        }
        var result = new Long2IntOpenHashMap();
        for (long packed : selected) {
            var pos = BlockPos.of(packed);
            if (selected.contains(pos.west().asLong())) continue;
            int length = 1;
            while (selected.contains(pos.offset(length, 0, 0).asLong())) length++;
            result.put(packed, length);
        }
        return result;
    }

    private int reconcile(int allowance) {
        var markers = chunks.get(pendingChunk);
        if (markers == null && pending.isEmpty()) { pending = null; return allowance; }
        if (markers == null) { markers = new Long2ObjectOpenHashMap<>(); chunks.put(pendingChunk, markers); }
        var old = markers.long2ObjectEntrySet().iterator();
        while (old.hasNext() && allowance > 0) {
            var entry = old.next();
            if (pending.get(entry.getLongKey()) != entry.getValue().length) {
                holder.removeElement(entry.getValue().display); old.remove(); allowance--;
            }
        }
        for (var entry : pending.long2IntEntrySet()) if (!markers.containsKey(entry.getLongKey())) {
            if (allowance == 0) return 0;
            markers.put(entry.getLongKey(), new Marker(marker(entry.getLongKey(), entry.getIntValue(), viewRange), entry.getIntValue()));
            allowance--;
        }
        // If removals exhausted the budget, complete them before advancing the chunk.
        if (markers.size() == pending.size()) { pending = null; if (markers.isEmpty()) chunks.remove(pendingChunk); }
        return allowance;
    }

    private ItemDisplayElement marker(long packed, int length, float range) {
        var display = createMarker(packed, length, range);
        holder.addElement(display);
        return display;
    }

    static ItemDisplayElement createMarker(long packed, int length, float range) {
        var stack = new ItemStack(Content.SCOPE_CONTROL);
        stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("scope_ore_marker"));
        stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(), List.of(0xFF55FF)));
        var display = new ItemDisplayElement(stack);
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        var pos = BlockPos.of(packed);
        // Override positions stay in world space when the control holder follows its viewer.
        display.setOverridePos(new Vec3(pos.getX() + length * .5, pos.getY() + .5, pos.getZ() + .5));
        display.setSendPositionUpdates(false);
        display.setScale(new Vector3f(length, 1, 1));
        display.setDisplaySize(0, 0);
        display.setViewRange(range);
        display.setGlowing(true);
        display.setGlowColorOverride(0xFF55FF);
        display.setBrightness(new net.minecraft.util.Brightness(15, 15));
        return display;
    }

    private static boolean inCone(Vec3 eye, Vec3 look, double x, double y, double z, double radius) {
        double dx = x-eye.x, dy = y-eye.y, dz = z-eye.z;
        return dx*look.x + dy*look.y + dz*look.z >= COS*Math.sqrt(dx*dx+dy*dy+dz*dz)-radius;
    }
}
