package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.CartographerBagTrackingAccess;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;

/** Sparse, server-only map inventories. The carrier contains only an identity and selected scale. */
public final class CartographerBags {
    private static final String ID = "govnoshevanie2:cartographer_bag", SCALE = "govnoshevanie2:cartographer_bag_scale";
    private static final Map<UUID, CartographerBagMenu> OPEN = new HashMap<>();
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private CartographerBags() {}

    record Cell(net.minecraft.resources.ResourceKey<Level> dimension, int scale, int x, int z) {}
    record StoredMap(ItemStack stack, int x, int z, int scale, net.minecraft.resources.ResourceKey<Level> dimension) {
        static final Codec<StoredMap> CODEC = RecordCodecBuilder.create(i -> i.group(
                ItemStack.CODEC.fieldOf("item").forGetter(StoredMap::stack),
                Codec.INT.fieldOf("center_x").forGetter(StoredMap::x), Codec.INT.fieldOf("center_z").forGetter(StoredMap::z),
                Codec.intRange(0, 4).fieldOf("scale").forGetter(StoredMap::scale),
                Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(StoredMap::dimension)
        ).apply(i, StoredMap::new));
        Cell cell() { int width = 128 << scale; return new Cell(dimension, scale, Math.floorDiv(x + 64, width), Math.floorDiv(z + 64, width)); }
    }
    private record Entry(long slot, StoredMap map) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("slot").forGetter(Entry::slot),
                StoredMap.CODEC.fieldOf("map").forGetter(Entry::map)).apply(i, Entry::new));
    }
    static final class Storage extends SavedData {
        static final java.util.function.Supplier<Storage> FACTORY = () -> new Storage(List.of());
        static final Codec<Storage> CODEC = Entry.CODEC.listOf().fieldOf("maps").xmap(Storage::new,
                s -> s.slots.entrySet().stream().map(e -> new Entry(e.getKey(), e.getValue())).toList()).codec();
        private final NavigableMap<Long, StoredMap> slots = new TreeMap<>();
        private Map<Cell, List<StoredMap>> index;
        private final LinkedHashMap<Cell, StoredMap> nearestCache = new LinkedHashMap<>(16, .75f, true);
        private ServerLevel level;
        Storage(List<Entry> saved) { for (Entry entry : saved) slots.put(entry.slot, entry.map); }
        ItemStack get(long slot) { StoredMap entry = slots.get(slot); return entry == null ? ItemStack.EMPTY : entry.stack; }
        void set(long slot, ItemStack stack) {
            if (stack.isEmpty()) { if (slots.remove(slot) != null) changed(); return; }
            if (!canStore(level, stack)) return;
            var data = MapItem.getSavedData(stack, level);
            slots.put(slot, new StoredMap(stack, data.centerX, data.centerZ, data.scale, data.dimension));
            changed();
        }
        ItemStack remove(long slot, int count) {
            ItemStack stack = get(slot);
            if (stack.isEmpty() || count <= 0) return ItemStack.EMPTY;
            ItemStack result = stack.split(count);
            if (stack.isEmpty()) slots.remove(slot);
            changed(); return result;
        }
        ItemStack take(long slot) { var old = slots.remove(slot); if (old == null) return ItemStack.EMPTY; changed(); return old.stack; }
        int cloneAllMaps(ServerPlayer player, int scale) {
            var maps = new LinkedHashMap<net.minecraft.world.level.saveddata.maps.MapId, Long>();
            for (var entry : slots.entrySet()) {
                StoredMap stored = entry.getValue();
                if (stored.scale != scale || !stored.dimension.equals(player.level().dimension())) continue;
                ItemStack stack = stored.stack;
                var mapId = stack.get(DataComponents.MAP_ID);
                if (mapId == null || maps.containsKey(mapId)) continue;
                var map = MapItem.getSavedData(stack, player.level());
                if (map != null && !map.locked && map.scale == scale
                        && map.dimension.equals(stored.dimension)) maps.put(mapId, entry.getKey());
            }
            if (maps.isEmpty()) return 0;

            int needed = maps.size(), available = 0;
            var inventory = player.getInventory();
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (stack.is(Items.MAP)) available += stack.getCount();
            }
            if (available < needed) return -1;

            var destinations = new HashMap<net.minecraft.world.level.saveddata.maps.MapId, Long>();
            for (var entry : slots.entrySet()) {
                ItemStack target = entry.getValue().stack;
                var mapId = target.get(DataComponents.MAP_ID);
                Long sourceSlot = mapId == null ? null : maps.get(mapId);
                if (sourceSlot == null || destinations.containsKey(mapId)) continue;
                ItemStack clone = slots.get(sourceSlot).stack;
                if (ItemStack.isSameItemSameComponents(target, clone)
                        && target.getCount() < target.getMaxStackSize()) destinations.put(mapId, entry.getKey());
            }

            var updates = new LinkedHashMap<Long, StoredMap>();
            var occupied = slots.navigableKeySet().iterator();
            Long nextOccupied = occupied.hasNext() ? occupied.next() : null;
            long freeCandidate = 0;
            boolean noMoreFreeSlots = false;
            for (var selected : maps.entrySet()) {
                long sourceSlot = selected.getValue();
                StoredMap stored = slots.get(sourceSlot);
                ItemStack clone = stored.stack.copyWithCount(1);
                Long destination = destinations.get(selected.getKey());
                if (destination != null) {
                    StoredMap target = slots.get(destination);
                    ItemStack grown = target.stack.copy();
                    grown.grow(1);
                    updates.put(destination, new StoredMap(grown, target.x, target.z,
                            target.scale, target.dimension));
                    continue;
                }

                if (noMoreFreeSlots) return -2;
                while (nextOccupied != null && nextOccupied <= freeCandidate) {
                    if (nextOccupied < freeCandidate) {
                        nextOccupied = occupied.hasNext() ? occupied.next() : null;
                        continue;
                    }
                    if (freeCandidate == Long.MAX_VALUE) return -2;
                    freeCandidate++;
                    nextOccupied = occupied.hasNext() ? occupied.next() : null;
                }
                long freeSlot = freeCandidate;
                if (freeCandidate == Long.MAX_VALUE) noMoreFreeSlots = true;
                else freeCandidate++;
                updates.put(freeSlot, new StoredMap(clone, stored.x, stored.z,
                        stored.scale, stored.dimension));
            }

            int remaining = needed;
            for (int slot = 0; slot < inventory.getContainerSize() && remaining > 0; slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (!stack.is(Items.MAP)) continue;
                int consumed = Math.min(remaining, stack.getCount());
                stack.shrink(consumed);
                remaining -= consumed;
            }
            slots.putAll(updates);
            changed();
            return needed;
        }
        void changed() { index = null; nearestCache.clear(); setDirty(); }
        Map<Cell, List<StoredMap>> index() {
            if (index == null) {
                Map<Cell, List<StoredMap>> built = new HashMap<>();
                for (StoredMap entry : slots.values()) if (!entry.stack.isEmpty()) {
                    built.computeIfAbsent(entry.cell(), ignored -> new ArrayList<>()).add(entry);
                }
                index = built;
            }
            return index;
        }
        StoredMap at(ServerPlayer player, int scale) {
            var matches = atAll(player, scale);
            if (!matches.isEmpty()) return matches.getFirst();
            var chunk = player.chunkPosition();
            var query = new Cell(player.level().dimension(), scale, chunk.x(), chunk.z());
            if (nearestCache.containsKey(query)) return nearestCache.get(query);
            StoredMap nearest = null;
            double best = Double.POSITIVE_INFINITY;
            int half = 64 << scale;
            double x = (chunk.x() << 4) + 8.0, z = (chunk.z() << 4) + 8.0;
            for (var entry : index().entrySet()) {
                var cell = entry.getKey();
                if (cell.scale() != scale || !cell.dimension().equals(player.level().dimension())) continue;
                StoredMap map = entry.getValue().getFirst();
                double dx = Math.max(0, Math.abs(x - map.x()) - half);
                double dz = Math.max(0, Math.abs(z - map.z()) - half);
                double distance = dx * dx + dz * dz;
                if (distance < best || distance == best && nearest != null
                        && (map.x() < nearest.x() || map.x() == nearest.x() && map.z() < nearest.z())) {
                    nearest = map;
                    best = distance;
                }
            }
            if (nearestCache.size() >= 16) nearestCache.remove(nearestCache.firstEntry().getKey());
            nearestCache.put(query, nearest);
            return nearest;
        }
        List<StoredMap> atAll(ServerPlayer player, int scale) {
            int width = 128 << scale;
            var chunk = player.chunkPosition();
            return index().getOrDefault(new Cell(player.level().dimension(), scale,
                    Math.floorDiv((chunk.x() << 4) + 72, width), Math.floorDiv((chunk.z() << 4) + 72, width)), List.of());
        }
    }

    static Optional<UUID> id(ItemStack stack) {
        if (!stack.is(Content.CARTOGRAPHER_BAG)) return Optional.empty();
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().read(ID, UUIDUtil.CODEC);
    }
    static UUID ensureId(ItemStack bag) {
        return id(bag).orElseGet(() -> {
            UUID uuid = UUID.randomUUID();
            CustomData.update(DataComponents.CUSTOM_DATA, bag, tag -> tag.store(ID, UUIDUtil.CODEC, uuid));
            return uuid;
        });
    }
    static int scale(ItemStack bag) {
        return Math.clamp(bag.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getIntOr(SCALE, 0), 0, 4);
    }
    static Storage storage(ServerLevel level, UUID uuid) {
        var type = new SavedDataType<>(Govnoshevanie2.id("cartographer_bags/" + uuid),
                Storage.FACTORY, Storage.CODEC, DataFixTypes.LEVEL);
        Storage data = level.getServer().overworld().getDataStorage().computeIfAbsent(type);
        data.level = level;
        return data;
    }
    static Storage heldStorage(ServerPlayer player, ItemStack bag) {
        UUID uuid = ensureId(bag);
        Session session = SESSIONS.computeIfAbsent(player.getUUID(), ignored -> new Session());
        if (!uuid.equals(session.bagId)) {
            session.bagId = uuid;
            session.storage = storage(player.level(), uuid);
        }
        return session.storage;
    }
    static Storage carriedStorage(ServerPlayer player, ItemStack bag) {
        Storage data = heldStorage(player, bag);
        Session session = SESSIONS.get(player.getUUID());
        session.carrier = player;
        if (!session.carried.contains(data)) session.carried.add(data);
        return data;
    }

    /** Bag maps in cells currently intersecting a tracking target, using each storage's cached cell index. */
    static List<StoredMap> visibleMaps(ServerPlayer player, List<SurveillanceCameras.Link> targets) {
        if (targets.isEmpty()) return List.of();
        var result = new LinkedHashMap<net.minecraft.world.level.saveddata.maps.MapId, StoredMap>();
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack bag = inventory.getItem(slot);
            if (!bag.is(Content.CARTOGRAPHER_BAG)) continue;
            id(bag).ifPresent(uuid -> {
                Storage data = storage(player.level(), uuid);
                Map<Cell, List<StoredMap>> index = data.index();
                for (SurveillanceCameras.Link target : targets) {
                    var loaded = SurveillanceCameras.loadedTarget(target);
                    var dimension = loaded == null ? target.position().dimension() : loaded.level().dimension();
                    if (!dimension.equals(player.level().dimension())) continue;
                    double x = loaded == null ? target.position().pos().getX() + 0.5 : loaded.getX();
                    double z = loaded == null ? target.position().pos().getZ() + 0.5 : loaded.getZ();
                    for (int scale = 0; scale <= 4; scale++) {
                        int width = 128 << scale;
                        Cell cell = new Cell(dimension, scale, Math.floorDiv((int) Math.floor(x) + 64, width),
                                Math.floorDiv((int) Math.floor(z) + 64, width));
                        for (StoredMap map : index.getOrDefault(cell, List.of())) {
                            var mapId = map.stack().get(DataComponents.MAP_ID);
                            if (mapId != null) result.putIfAbsent(mapId, map);
                        }
                    }
                }
            });
        }
        return List.copyOf(result.values());
    }

    /** One native terrain update per carrier/tick, shared fairly across bags and map scales. */
    private static void updateCarriedMaps(Session session) {
        ServerPlayer player = session.carrier;
        int count = session.carried.size() * 5;
        if (count == 0) return;
        try {
            if (player.isRemoved() || !player.isAlive() || player.isSpectator()) return;
            for (int attempt = 0; attempt < count; attempt++) {
                long cursor = session.mapCursor++;
                int candidate = (int) (cursor % count);
                var matches = session.carried.get(candidate / 5).atAll(player, candidate % 5);
                if (matches.isEmpty()) continue;
                long pass = cursor / count;
                var entry = matches.get((int) (pass % matches.size()));
                var map = MapItem.getSavedData(entry.stack, player.level());
                if (map == null || map.locked || !map.dimension.equals(player.level().dimension())) continue;
                // Other holders can remove vanilla tracking for a map hidden inside a bag.
                // Keep its 16-column traversal advancing even when that tracker is recreated.
                var tracking = (CartographerBagTrackingAccess) map;
                boolean alreadyTracked = tracking.gv2$mapPlayers().containsKey(player);
                var holder = map.getHoldingPlayer(player);
                holder.step = (int) ((pass / matches.size()) & 15) - 1;
                try {
                    ((MapItem) Content.CARTOGRAPHER_BAG).update(player.level(), player, map);
                } finally {
                    // Hidden maps need no packet tracker retaining the carrier after they leave.
                    // Preserve existing trackers for maps actually viewed by this or other players.
                    if (!alreadyTracked) {
                        tracking.gv2$mapPlayers().remove(player, holder);
                        tracking.gv2$mapHolders().remove(holder);
                    }
                }
                break;
            }
        } finally {
            session.carried.clear();
        }
    }
    static boolean canStore(ServerLevel level, ItemStack stack) {
        if (level == null || stack.isEmpty() || stack.is(Content.CARTOGRAPHER_BAG) || !(stack.getItem() instanceof MapItem)) return false;
        var data = MapItem.getSavedData(stack, level);
        return data != null && !data.locked;
    }
    static void release(UUID id, CartographerBagMenu menu) { OPEN.remove(id, menu); }

    static InteractionResult use(Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer owner) || !player.getItemInHand(hand).is(Content.CARTOGRAPHER_BAG)) return InteractionResult.PASS;
        if (player.isSpectator()) return InteractionResult.FAIL;
        ItemStack bag = player.getItemInHand(hand);
        UUID id = ensureId(bag);
        Session session = SESSIONS.computeIfAbsent(player.getUUID(), ignored -> new Session());
        session.lastUse = owner.level().getServer().overworld().getGameTime();
        session.closePreview();
        if (owner.isShiftKeyDown()) {
            int scale = (scale(bag) + 1) % 5;
            CustomData.update(DataComponents.CUSTOM_DATA, bag, tag -> tag.putInt(SCALE, scale));
            bag.remove(DataComponents.MAP_ID);
            owner.sendSystemMessage(Component.translatable("text.govnoshevanie2.cartographer_bag.scale", 1 << scale), true);
            owner.containerMenu.broadcastChanges(); return InteractionResult.SUCCESS;
        }
        if (OPEN.containsKey(id)) {
            owner.sendSystemMessage(Component.translatable("text.govnoshevanie2.cartographer_bag.busy"), true);
            return InteractionResult.FAIL;
        }
        int slot = hand == InteractionHand.OFF_HAND ? net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND : owner.getInventory().getSelectedSlot();
        Storage data = storage(owner.level(), id);
        bag.remove(DataComponents.MAP_ID);
        owner.openMenu(new SimpleMenuProvider((menuId, inventory, ignored) -> {
            var menu = new CartographerBagMenu(menuId, owner, bag, slot, id, data);
            OPEN.put(id, menu); return menu;
        }, Component.translatable("container.govnoshevanie2.cartographer_bag")));
        return InteractionResult.SUCCESS;
    }

    public static boolean swing(ServerPlayer player, InteractionHand hand) {
        if (!player.isShiftKeyDown() || player.isSpectator()) return false;
        ItemStack bag = held(player);
        if (bag.isEmpty()) return false;
        var session = SESSIONS.computeIfAbsent(player.getUUID(), ignored -> new Session());
        long now = player.level().getServer().overworld().getGameTime();
        if (now - session.lastUse < 3 || now - session.lastToggle < 8) return true;
        session.lastToggle = now;
        if (session.preview != null) { session.closePreview(); return true; }
        UUID uuid = ensureId(bag);
        session.preview = CartographerBagPreview.create(player, uuid, scale(bag), storage(player.level(), uuid));
        if (session.preview == null) player.sendSystemMessage(Component.translatable("text.govnoshevanie2.cartographer_bag.empty"), true);
        return true;
    }
    static ItemStack held(Player player) {
        if (player.getMainHandItem().is(Content.CARTOGRAPHER_BAG)) return player.getMainHandItem();
        if (player.getOffhandItem().is(Content.CARTOGRAPHER_BAG)) return player.getOffhandItem();
        return ItemStack.EMPTY;
    }
    static boolean carries(ServerPlayer player, UUID bag) {
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (bag.equals(id(inventory.getItem(slot)).orElse(null))) return true;
        }
        // Moving the bag between inventory slots must not close the projection.
        return bag.equals(id(player.containerMenu.getCarried()).orElse(null));
    }
    static boolean isCurrentPreview(ServerPlayer player, CartographerBagPreview preview) {
        return previewFor(player) == preview;
    }
    static CartographerBagPreview previewFor(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        return session == null ? null : session.preview;
    }
    static void mapMarksChanged(net.minecraft.world.level.saveddata.maps.MapId mapId) {
        if (mapId == null) return;
        for (Session session : SESSIONS.values()) {
            if (session.preview != null) session.preview.sourceMarksChanged(mapId.id());
        }
    }
    private static final class Session {
        long lastUse = Long.MIN_VALUE / 2, lastToggle = Long.MIN_VALUE / 2;
        CartographerBagPreview preview;
        UUID bagId;
        Storage storage;
        ServerPlayer carrier;
        final List<Storage> carried = new ArrayList<>();
        long mapCursor;
        void closePreview() { if (preview != null) { preview.close(); preview = null; } }
    }
    public static void initialize() {
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> use(player, hand));
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) ->
                player instanceof ServerPlayer p && swing(p, hand) ? InteractionResult.FAIL : InteractionResult.PASS);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                player instanceof ServerPlayer p && swing(p, hand) ? InteractionResult.FAIL : InteractionResult.PASS);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (Session session : SESSIONS.values()) {
                updateCarriedMaps(session);
                if (session.preview != null && !session.preview.tick()) session.closePreview();
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Session session = SESSIONS.remove(handler.player.getUUID()); if (session != null) session.closePreview();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { SESSIONS.values().forEach(Session::closePreview); SESSIONS.clear(); OPEN.clear(); });
    }
}
