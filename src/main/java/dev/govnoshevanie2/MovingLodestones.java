package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;

/** Stable compass identities; neither piston movement nor idle ticks scan inventories. */
public final class MovingLodestones {
    private static final String ID = "govnoshevanie2:lodestone";
    private MovingLodestones() {}

    private record Entry(UUID id, BlockPos origin, Optional<BlockPos> position) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(Entry::id),
                BlockPos.CODEC.fieldOf("origin").forGetter(Entry::origin),
                BlockPos.CODEC.optionalFieldOf("position").forGetter(Entry::position)
        ).apply(i, Entry::new));
    }

    private static final class Storage extends SavedData {
        static final Codec<Storage> CODEC = Entry.CODEC.listOf().fieldOf("lodestones")
                .xmap(Storage::new, s -> List.copyOf(s.entries.values())).codec();
        static final SavedDataType<Storage> TYPE = new SavedDataType<>(Govnoshevanie2.id("moving_lodestones"),
                () -> new Storage(List.of()), CODEC, DataFixTypes.LEVEL);
        final Map<UUID, Entry> entries = new LinkedHashMap<>();
        final Map<BlockPos, UUID> current = new HashMap<>();
        final Map<BlockPos, UUID> legacy = new HashMap<>();

        Storage(List<Entry> saved) {
            for (Entry entry : saved) {
                entries.put(entry.id, entry);
                legacy.putIfAbsent(entry.origin, entry.id);
                entry.position.ifPresent(pos -> current.put(pos, entry.id));
            }
        }

        UUID identify(BlockPos pos) {
            UUID known = current.get(pos);
            if (known != null) return known;
            UUID id = UUID.randomUUID();
            BlockPos immutable = pos.immutable();
            entries.put(id, new Entry(id, immutable, Optional.of(immutable)));
            current.put(immutable, id);
            legacy.putIfAbsent(immutable, id);
            setDirty();
            return id;
        }

        void remove(BlockPos pos) {
            UUID id = current.remove(pos);
            if (id == null) return;
            Entry old = entries.get(id);
            entries.put(id, new Entry(id, old.origin, Optional.empty()));
            setDirty();
        }
    }

    private static Storage storage(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Storage.TYPE);
    }

    /** Receives only lodestone sources captured before a successful native move. */
    public static void moved(ServerLevel level, Map<BlockPos, BlockPos> moves) {
        if (moves.isEmpty()) return;
        Storage saved = storage(level);
        Map<UUID, BlockPos> destinations = new LinkedHashMap<>();
        // Snapshot all identities before removing sources: adjacent stones may exchange old positions.
        moves.forEach((source, destination) -> destinations.put(saved.identify(source), destination.immutable()));
        moves.keySet().forEach(saved.current::remove);
        destinations.forEach((id, destination) -> {
            UUID replaced = saved.current.get(destination);
            if (replaced != null && !destinations.containsKey(replaced)) saved.remove(destination);
            Entry old = saved.entries.get(id);
            saved.entries.put(id, new Entry(id, old.origin, Optional.of(destination)));
            saved.current.put(destination, id);
        });
        saved.setDirty();
    }

    /** Tag both native binding paths, including split/creative compass copies. */
    public static void bind(ServerLevel level, ItemStack stack) {
        LodestoneTracker tracker = stack.get(DataComponents.LODESTONE_TRACKER);
        if (tracker == null || !tracker.tracked() || tracker.target().isEmpty()) return;
        GlobalPos target = tracker.target().get();
        ServerLevel destination = level.getServer().getLevel(target.dimension());
        if (destination == null || !PistonLinks.matches(destination, target.pos(), Blocks.LODESTONE)) return;
        setId(stack, storage(destination).identify(target.pos()));
    }

    private static void setId(ItemStack stack, UUID id) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.store(ID, UUIDUtil.CODEC, id));
    }

    /** Resolve stored legacy compasses lazily, before vanilla can discard their previous target. */
    public static void refresh(ServerLevel level, ItemStack stack) {
        LodestoneTracker tracker = stack.get(DataComponents.LODESTONE_TRACKER);
        if (tracker == null || !tracker.tracked() || tracker.target().isEmpty()) return;
        GlobalPos target = tracker.target().get();
        ServerLevel destination = level.getServer().getLevel(target.dimension());
        if (destination == null) return;
        Storage saved = storage(destination);
        Optional<UUID> tagged = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().read(ID, UUIDUtil.CODEC);
        UUID id = tagged.orElseGet(() -> saved.legacy.get(target.pos()));
        if (id == null) {
            if (!PistonLinks.matches(destination, target.pos(), Blocks.LODESTONE)) return;
            id = saved.identify(target.pos());
        }
        Entry entry = saved.entries.get(id);
        if (entry == null) return;
        if (tagged.isEmpty()) setId(stack, id);
        Optional<GlobalPos> updated = entry.position.map(pos -> GlobalPos.of(target.dimension(), pos));
        if (!updated.equals(tracker.target()))
            stack.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(updated, true));
    }

    /** Native POI updates lag piston placeholders and their final block replacement. */
    public static LodestoneTracker tick(LodestoneTracker tracker, ServerLevel level) {
        if (tracker.tracked() && tracker.target().isPresent()) {
            GlobalPos target = tracker.target().get();
            if (target.dimension().equals(level.dimension())
                    && PistonLinks.matches(level, target.pos(), Blocks.LODESTONE)) return tracker;
        }
        return tracker.tick(level);
    }

    public static void changed(LevelChunk chunk, BlockPos pos, BlockState before, BlockState after) {
        if (!(chunk.getLevel() instanceof ServerLevel level) || before == null
                || PistonLinks.reserved(level, pos) || after.is(Blocks.LODESTONE)) return;
        if (before.is(Blocks.LODESTONE) || before.is(Blocks.MOVING_PISTON)) storage(level).remove(pos);
    }
}
