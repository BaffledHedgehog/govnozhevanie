package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.*;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** One durable inventory per pair; endpoint chunks and piston NBT contain only identities. */
public final class LinkedBarrels {
    private record Endpoint(UUID id, long position) {
        static final Codec<Endpoint> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(Endpoint::id),
                Codec.LONG.fieldOf("position").forGetter(Endpoint::position)).apply(i, Endpoint::new));
    }
    static final class Stock {
        static final Codec<Stock> CODEC = RecordCodecBuilder.create(i -> i.group(
                Endpoint.CODEC.listOf().fieldOf("endpoints").forGetter(Stock::endpoints),
                ItemStack.OPTIONAL_CODEC.listOf().fieldOf("items").forGetter(s -> s.items)).apply(i, Stock::new));
        final LinkedHashMap<UUID, Long> positions = new LinkedHashMap<>();
        final NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
        Stock(List<Endpoint> endpoints, List<ItemStack> items) {
            if (endpoints.size() > 2 || items.size() > 27) throw new IllegalArgumentException("Invalid linked barrel inventory");
            for (var e : endpoints) positions.put(e.id, e.position);
            for (int n = 0; n < items.size(); n++) this.items.set(n, items.get(n));
        }
        List<Endpoint> endpoints() { return positions.entrySet().stream().map(e -> new Endpoint(e.getKey(), e.getValue())).toList(); }
    }
    static final class Data extends SavedData {
        static final Codec<Data> CODEC = Stock.CODEC.listOf().xmap(Data::new, d -> List.copyOf(d.stocks));
        static final SavedDataType<Data> TYPE = new SavedDataType<>(Govnoshevanie2.id("linked_barrels"),
                () -> new Data(List.of()), CODEC, DataFixTypes.LEVEL);
        final Set<Stock> stocks = Collections.newSetFromMap(new IdentityHashMap<>());
        final Map<UUID, Stock> byEndpoint = new HashMap<>();
        Data(List<Stock> stocks) {
            for (var stock : stocks) {
                this.stocks.add(stock);
                for (var id : stock.positions.keySet())
                    if (byEndpoint.put(id, stock) != null) throw new IllegalArgumentException("Duplicate linked barrel endpoint");
            }
        }
    }
    private static final AttachmentType<GlobalPos> PENDING = AttachmentRegistry.create(Govnoshevanie2.id("barrel_pending"),
            b -> b.persistent(GlobalPos.CODEC).copyOnDeath());
    private static final IdentityHashMap<ServerLevel, Map<Stock, Map<ServerPlayer, WorldBeam>>> BEAMS = new IdentityHashMap<>();
    private static final Map<ServerPlayer, WorldBeam> PENDING_BEAMS = new IdentityHashMap<>();
    private static final Map<ServerLevel, Set<BlockPos>> OUTPUT_REFRESH = new IdentityHashMap<>();
    private record BreakMark(UUID endpoint, GlobalPos peer) {}
    private static final Map<ServerPlayer, BreakMark> BREAKS = new IdentityHashMap<>();
    private LinkedBarrels() {}
    static Data data(ServerLevel level) { return level.getDataStorage().computeIfAbsent(Data.TYPE); }
    static Stock bind(ServerLevel level, LinkedBarrelBlockEntity barrel) {
        Data data = data(level); Stock stock = data.byEndpoint.get(barrel.endpoint);
        if (stock != null && !Objects.equals(stock.positions.get(barrel.endpoint), barrel.getBlockPos().asLong())) {
            BlockPos old = BlockPos.of(stock.positions.get(barrel.endpoint));
            var oldChunk = level.getChunkSource().getChunkNow(old.getX() >> 4, old.getZ() >> 4);
            if (oldChunk != null && oldChunk.getBlockEntity(old) instanceof LinkedBarrelBlockEntity existing
                    && existing != barrel && existing.endpoint.equals(barrel.endpoint) && !PistonBlockEntities.reserved(level, old)) {
                // A creative NBT copy is a fresh empty endpoint, never a third access to stock.
                barrel.endpoint = UUID.randomUUID(); stock = null;
            }
        }
        if (stock == null) {
            stock = new Stock(List.of(new Endpoint(barrel.endpoint, barrel.getBlockPos().asLong())), List.of());
            data.stocks.add(stock); data.byEndpoint.put(barrel.endpoint, stock); data.setDirty();
        } else if (!Objects.equals(stock.positions.get(barrel.endpoint), barrel.getBlockPos().asLong())) {
            // Piston cargo keeps its endpoint identity, so its peer follows the new position.
            stock.positions.put(barrel.endpoint, barrel.getBlockPos().asLong()); data.setDirty();
        }
        return stock;
    }
    static NonNullList<ItemStack> items(ServerLevel level, LinkedBarrelBlockEntity barrel) { return bind(level, barrel).items; }
    static void changed(ServerLevel level, LinkedBarrelBlockEntity barrel) {
        Stock stock = bind(level, barrel); data(level).setDirty();
        for (long position : stock.positions.values()) {
            var pos = BlockPos.of(position);
            if (level.hasChunkAt(pos)) level.updateNeighbourForOutputSignal(pos, Content.LINKED_BARREL);
        }
    }
    static boolean connect(ServerLevel level, LinkedBarrelBlockEntity first, LinkedBarrelBlockEntity second) {
        if (first == second || first.isRemoved() || second.isRemoved()) return false;
        return connect(level, first.endpoint, second.endpoint);
    }
    private static boolean connect(ServerLevel level, UUID first, UUID second) {
        Data data = data(level); Stock a = data.byEndpoint.get(first), b = data.byEndpoint.get(second);
        if (a == null || b == null || a == b || a.positions.size() != 1 || b.positions.size() != 1) return false;
        // Plan on copies before changing either owner. A full pair never destroys excess stock.
        var merged = NonNullList.withSize(27, ItemStack.EMPTY);
        for (int n = 0; n < 27; n++) merged.set(n, a.items.get(n).copy());
        for (var original : b.items) {
            var remaining = original.copy();
            for (int n = 0; n < 27 && !remaining.isEmpty(); n++) {
                var existing = merged.get(n);
                if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, remaining)) {
                    int count = Math.min(remaining.getCount(), Math.min(64, existing.getMaxStackSize()) - existing.getCount());
                    if (count > 0) { existing.grow(count); remaining.shrink(count); }
                }
            }
            for (int n = 0; n < 27 && !remaining.isEmpty(); n++) if (merged.get(n).isEmpty()) {
                int count = Math.min(remaining.getCount(), Math.min(64, remaining.getMaxStackSize()));
                merged.set(n, remaining.copyWithCount(count)); remaining.shrink(count);
            }
            if (!remaining.isEmpty()) return false;
        }
        closeMenus(level, a, b);
        for (int n = 0; n < 27; n++) a.items.set(n, merged.get(n));
        b.items.clear(); a.positions.putAll(b.positions); data.byEndpoint.put(second, a); data.stocks.remove(b); data.setDirty();
        for (long position : a.positions.values()) {
            BlockPos pos = BlockPos.of(position);
            if (level.hasChunkAt(pos)) {
                level.updateNeighbourForOutputSignal(pos, Content.LINKED_BARREL); connectionSound(level, pos);
            }
        }
        return true;
    }
    static void remove(ServerLevel level, LinkedBarrelBlockEntity barrel) {
        Data data = data(level); Stock stock = data.byEndpoint.remove(barrel.endpoint);
        if (stock == null) return;
        level.playSound(null, barrel.getBlockPos(), SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, .5f, 1);
        level.playSound(null, barrel.getBlockPos(), SoundEvents.ENDER_CHEST_CLOSE, SoundSource.BLOCKS, .35f, 1);
        closeMenus(level, stock); stock.positions.remove(barrel.endpoint); data.setDirty();
        var views = BEAMS.get(level); var removed = views == null ? null : views.remove(stock);
        if (removed != null) removed.values().forEach(WorldBeam::close);
        if (stock.positions.isEmpty()) {
            // Remove ownership before callbacks/drop creation. A second break cannot spend it again.
            data.stocks.remove(stock);
            var drops = stock.items.stream().filter(s -> !s.isEmpty()).map(ItemStack::copy).toList(); stock.items.clear();
            for (var drop : drops) Containers.dropItemStack(level, barrel.getBlockPos().getX() + .5,
                    barrel.getBlockPos().getY() + .5, barrel.getBlockPos().getZ() + .5, drop);
        }
    }
    private static void closeMenus(ServerLevel level, Stock... stocks) {
        var ids = new HashSet<UUID>(); for (var stock : stocks) ids.addAll(stock.positions.keySet());
        for (var player : level.players()) if (player.containerMenu != player.inventoryMenu
                && player.containerMenu.slots.stream().anyMatch(s -> s.container instanceof LinkedBarrelBlockEntity b && ids.contains(b.endpoint)))
            player.closeContainer();
    }
    static void placed(ServerPlayer player, LinkedBarrelBlockEntity barrel) {
        var level = player.level(); var data = data(level); var marker = (AttachmentTarget)player;
        var first = marker.getAttached(PENDING); UUID firstId = null;
        if (first != null && first.dimension().equals(level.dimension()))
            for (var stock : data.stocks) if (stock.positions.size() == 1)
                for (var entry : stock.positions.entrySet()) if (entry.getValue() == first.pos().asLong()) firstId = entry.getKey();
        if (firstId != null && firstId.equals(barrel.endpoint)) return;
        if (firstId != null && connect(level, firstId, barrel.endpoint)) {
            marker.removeAttached(PENDING); var preview = PENDING_BEAMS.remove(player); if (preview != null) preview.close();
            player.sendSystemMessage(Component.translatable("text.govnoshevanie2.linked_barrel.connected").withStyle(ChatFormatting.GREEN));
        } else {
            marker.setAttached(PENDING, GlobalPos.of(level.dimension(), barrel.getBlockPos().immutable()));
            connectionSound(level, barrel.getBlockPos());
            player.sendSystemMessage(Component.translatable(firstId == null ? "text.govnoshevanie2.linked_barrel.first" : "text.govnoshevanie2.linked_barrel.full").withStyle(ChatFormatting.YELLOW));
        }
    }
    private static void connectionSound(ServerLevel level, BlockPos pos) {
        level.playSound(null, pos, SoundEvents.BARREL_OPEN, SoundSource.BLOCKS, .5f, 1);
        level.playSound(null, pos, SoundEvents.ENDER_CHEST_OPEN, SoundSource.BLOCKS, .5f, 1);
    }
    public static void initialize() {
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof LinkedBarrelBlockEntity barrel) {
                bind(level, barrel);
                // A peer may have changed the stock while this endpoint was
                // unloaded. Refresh attached comparators after publication.
                OUTPUT_REFRESH.computeIfAbsent(level, key -> new LinkedHashSet<>()).add(barrel.getBlockPos().immutable());
            }
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            var pending = OUTPUT_REFRESH.get(level);
            if (pending != null) {
                int x = chunk.getPos().x(), z = chunk.getPos().z();
                pending.removeIf(pos -> (pos.getX() >> 4) == x && (pos.getZ() >> 4) == z);
                if (pending.isEmpty()) OUTPUT_REFRESH.remove(level);
            }
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            refreshOutputs(level);
            if (level.getGameTime() % 5 != 0) return;
            var runtime = BEAMS.computeIfAbsent(level, l -> new IdentityHashMap<>());
            var data = data(level);
            var old = runtime.entrySet().iterator();
            while (old.hasNext()) { var entry = old.next(); if (!data.stocks.contains(entry.getKey()) || entry.getKey().positions.size() != 2 || level.players().isEmpty()) {
                entry.getValue().values().forEach(WorldBeam::close); old.remove();
            }}
            if (level.players().isEmpty()) return;
            for (var player : level.players()) {
                var marker = (AttachmentTarget)player; var pending = marker.getAttached(PENDING);
                boolean valid = pending != null && pending.dimension().equals(level.dimension())
                        && data.stocks.stream().anyMatch(s -> s.positions.size() == 1 && s.positions.containsValue(pending.pos().asLong()));
                if (valid && player.connection.hasClientLoaded())
                    PENDING_BEAMS.computeIfAbsent(player, p -> new WorldBeam(p, Govnoshevanie2.id("linked_barrel_laser")))
                            .update(player.getBoundingBox().getCenter(), Vec3.atCenterOf(pending.pos()));
                else {
                    var preview = PENDING_BEAMS.remove(player); if (preview != null) preview.close();
                    if (pending != null && pending.dimension().equals(level.dimension()) && !valid) marker.removeAttached(PENDING);
                }
            }
            for (var stock : data.stocks) if (stock.positions.size() == 2) {
                var ends = stock.positions.values().iterator(); Vec3 a = Vec3.atCenterOf(BlockPos.of(ends.next())), b = Vec3.atCenterOf(BlockPos.of(ends.next()));
                var views = runtime.computeIfAbsent(stock, s -> new IdentityHashMap<>());
                var entries = views.entrySet().iterator();
                while (entries.hasNext()) { var entry = entries.next(); var p = entry.getKey();
                    if (p.isRemoved() || p.level() != level || !p.connection.hasClientLoaded() || !WorldBeam.inRange(p, a, b)) { entry.getValue().close(); entries.remove(); }
                }
                for (var player : level.players()) if (player.connection.hasClientLoaded() && WorldBeam.inRange(player, a, b))
                    views.computeIfAbsent(player, p -> new WorldBeam(p, Govnoshevanie2.id("linked_barrel_laser"))).update(a, b);
            }
        });
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, entity) -> {
            if (world instanceof ServerLevel level && player instanceof ServerPlayer serverPlayer && entity instanceof LinkedBarrelBlockEntity barrel && player.isShiftKeyDown()) {
                var stock = bind(level, barrel);
                for (var entry : stock.positions.entrySet()) if (!entry.getKey().equals(barrel.endpoint))
                    BREAKS.put(serverPlayer, new BreakMark(barrel.endpoint, GlobalPos.of(level.dimension(), BlockPos.of(entry.getValue()))));
            }
            return true;
        });
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, entity) -> {
            if (player instanceof ServerPlayer serverPlayer) { var mark = BREAKS.remove(serverPlayer);
                if (mark != null && entity instanceof LinkedBarrelBlockEntity barrel && mark.endpoint.equals(barrel.endpoint))
                    ((AttachmentTarget)player).setAttached(PENDING, mark.peer);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            BREAKS.remove(handler.player);
            var preview = PENDING_BEAMS.remove(handler.player); if (preview != null) preview.close();
            for (var runtime : BEAMS.values()) for (var views : runtime.values()) { var beam = views.remove(handler.player); if (beam != null) beam.close(); }
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            OUTPUT_REFRESH.remove(level);
            var runtime = BEAMS.remove(level); if (runtime != null) for (var views : runtime.values()) views.values().forEach(WorldBeam::close);
            var previews = PENDING_BEAMS.entrySet().iterator();
            while (previews.hasNext()) { var entry = previews.next(); if (entry.getKey().level() == level) { entry.getValue().close(); previews.remove(); } }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { BEAMS.clear(); BREAKS.clear(); OUTPUT_REFRESH.clear(); PENDING_BEAMS.values().forEach(WorldBeam::close); PENDING_BEAMS.clear(); });
    }

    /** Lazy BE publication/comparator callbacks may queue more work; drain before calling either. */
    static void refreshOutputs(ServerLevel level) {
        var refresh = OUTPUT_REFRESH.get(level);
        if (refresh == null || refresh.isEmpty()) return;
        var batch = new ArrayList<BlockPos>(Math.min(16, refresh.size()));
        var iterator = refresh.iterator();
        while (iterator.hasNext() && batch.size() < 16) {
            batch.add(iterator.next()); iterator.remove();
        }
        if (refresh.isEmpty()) OUTPUT_REFRESH.remove(level);
        for (var pos : batch) {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            // An unloaded endpoint queues itself again when its BE is published.
            if (chunk != null && chunk.getBlockEntity(pos) instanceof LinkedBarrelBlockEntity)
                level.updateNeighbourForOutputSignal(pos, Content.LINKED_BARREL);
        }
    }
}
