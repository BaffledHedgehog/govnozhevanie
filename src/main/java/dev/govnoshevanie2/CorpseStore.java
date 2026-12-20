package dev.govnoshevanie2;

import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.DataResult;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.RegistryOps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.Objects;
import java.util.function.Supplier;

/** Small durable file store for player corpses. Each corpse is an independent compressed NBT file. */
public final class CorpseStore {
    private static final com.mojang.serialization.Codec<List<ItemStack>> ITEMS_CODEC = ItemStack.OPTIONAL_CODEC.listOf();
    private static final com.mojang.serialization.Codec<List<VisualSlot>> VISUALS_CODEC = VisualSlot.CODEC.listOf();
    private record VisualSlot(int slot, ItemStack stack) {
        private static final com.mojang.serialization.Codec<VisualSlot> CODEC =
                com.mojang.serialization.codecs.RecordCodecBuilder.create(i -> i.group(
                        com.mojang.serialization.Codec.intRange(0, 5).fieldOf("slot").forGetter(VisualSlot::slot),
                        ItemStack.CODEC.fieldOf("item").forGetter(VisualSlot::stack)
                ).apply(i, VisualSlot::new));
    }
    public record Entry(UUID id, UUID owner, String ownerName, Identifier dimension, Vec3 position,
                        long created, int experience, List<ItemStack> items, ResolvableProfile profile,
                        Optional<GlobalPos> safety, List<ItemStack> visuals) {
        public Entry {
            items = copyItems(items);
            safety = safety == null ? Optional.empty() : safety;
            visuals = copyItems(visuals);
        }

        public Entry(UUID id, UUID owner, String ownerName, Identifier dimension, Vec3 position,
                     long created, int experience, List<ItemStack> items, ResolvableProfile profile,
                     Optional<GlobalPos> safety) {
            this(id, owner, ownerName, dimension, position, created, experience, items, profile, safety, List.of());
        }

        @Override public List<ItemStack> items() { return copyItems(items); }
        @Override public List<ItemStack> visuals() { return copyItems(visuals); }
    }

    /** Metadata-only view for listings. */
    public record Metadata(UUID id, UUID owner, String ownerName, Identifier dimension, Vec3 position,
                          long created, int experience, Optional<GlobalPos> safety) {}

    private final Path directory;
    private final Supplier<? extends HolderLookup.Provider> registries;

    public CorpseStore(Path directory, HolderLookup.Provider registries) {
        this(directory, () -> registries);
    }

    public CorpseStore(Path directory, Supplier<? extends HolderLookup.Provider> registries) {
        this.directory = directory.toAbsolutePath().normalize();
        this.registries = Objects.requireNonNull(registries);
    }

    // Nexus publications replace registry views and retarget their holder owners.
    // Keeping RegistryOps from server startup rejects even vanilla enchantments later.
    private DynamicOps<Tag> ops() { return RegistryOps.create(NbtOps.INSTANCE, registries.get()); }

    public synchronized void create(Entry entry) throws IOException {
        Path target = path(entry.id());
        Files.createDirectories(directory);
        if (Files.exists(target)) throw new IOException("Corpse already exists: " + entry.id());
        writeAtomic(entry, target);
    }

    public synchronized Optional<Entry> get(UUID id) throws IOException {
        Path source = path(id);
        if (!Files.exists(source)) return Optional.empty();
        return Optional.of(decode(NbtIo.readCompressed(source, NbtAccounter.create(32L * 1024 * 1024))));
    }

    /** Claims are at-most-once: the durable file is renamed away before contents are returned. */
    public synchronized Optional<Entry> claim(UUID id) throws IOException {
        Path source = path(id);
        if (!Files.exists(source)) return Optional.empty();
        Path claimed = directory.resolve(id + ".claim");
        moveFile(source, claimed, false);
        Entry entry = decode(NbtIo.readCompressed(claimed, NbtAccounter.create(32L * 1024 * 1024)));
        Files.delete(claimed);
        return Optional.of(entry);
    }

    public synchronized void move(UUID id, Identifier dimension, Vec3 position) throws IOException {
        Path source = path(id);
        if (!Files.exists(source)) throw new IOException("Unknown corpse: " + id);
        Entry old = decode(NbtIo.readCompressed(source, NbtAccounter.create(32L * 1024 * 1024)));
        writeAtomic(new Entry(old.id(), old.owner(), old.ownerName(), dimension, position, old.created(),
                old.experience(), old.items(), old.profile(), old.safety(), old.visuals()), source);
    }

    /** Reads metadata from individual files; callers should use this only for explicit listings. */
    public synchronized List<Metadata> listForOwner(UUID owner) throws IOException {
        List<Metadata> result = new ArrayList<>();
        if (!Files.isDirectory(directory)) return List.of();
        try (var files = Files.newDirectoryStream(directory, "*.dat")) {
            for (Path file : files) {
                Metadata metadata = decodeMetadata(NbtIo.readCompressed(file, NbtAccounter.create(32L * 1024 * 1024)));
                if (owner.equals(metadata.owner())) result.add(metadata);
            }
        }
        return List.copyOf(result);
    }

    public synchronized List<Metadata> list() throws IOException {
        List<Metadata> result = new ArrayList<>();
        if (!Files.isDirectory(directory)) return List.of();
        try (var files = Files.newDirectoryStream(directory, "*.dat")) {
            for (Path file : files) result.add(decodeMetadata(NbtIo.readCompressed(file, NbtAccounter.create(32L * 1024 * 1024))));
        }
        return List.copyOf(result);
    }

    private Path path(UUID id) { return directory.resolve(id + ".dat"); }

    private void writeAtomic(Entry entry, Path target) throws IOException {
        CompoundTag tag = encode(entry);
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, entry.id().toString(), ".tmp");
        try {
            NbtIo.writeCompressed(tag, temp);
            moveFile(temp, target, true);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void moveFile(Path from, Path to, boolean replace) throws IOException {
        try {
            if (replace) Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            if (replace) Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(from, to);
        }
    }

    private CompoundTag encode(Entry entry) throws IOException {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", entry.id().toString());
        tag.putString("Owner", entry.owner().toString());
        tag.putString("OwnerName", entry.ownerName());
        tag.putString("Dimension", entry.dimension().toString());
        tag.putDouble("X", entry.position().x);
        tag.putDouble("Y", entry.position().y);
        tag.putDouble("Z", entry.position().z);
        tag.putLong("Created", entry.created());
        tag.putInt("Experience", entry.experience());
        if (entry.safety().isPresent()) tag.put("Safety", encodeValue(GlobalPos.CODEC, entry.safety().get()));
        Tag items = encodeValue(ITEMS_CODEC, entry.items());
        tag.put("Items", items);
        List<ItemStack> visuals = entry.visuals();
        List<VisualSlot> encodedVisuals = new ArrayList<>();
        for (int i = 0; i < Math.min(visuals.size(), 6); i++) {
            if (!visuals.get(i).isEmpty()) encodedVisuals.add(new VisualSlot(i, visuals.get(i)));
        }
        if (!encodedVisuals.isEmpty()) tag.put("Visuals", encodeValue(VISUALS_CODEC, encodedVisuals));
        if (entry.profile() != null) tag.put("Profile", encodeValue(ResolvableProfile.CODEC, entry.profile()));
        return tag;
    }

    private Entry decode(CompoundTag tag) throws IOException {
        Metadata metadata = decodeMetadata(tag);
        List<ItemStack> items = decodeValue(ITEMS_CODEC, tag.get("Items"));
        List<ItemStack> visuals = new ArrayList<>(java.util.Collections.nCopies(6, ItemStack.EMPTY));
        if (tag.contains("Visuals")) for (VisualSlot visual : decodeValue(VISUALS_CODEC, tag.get("Visuals"))) {
            if (!visuals.get(visual.slot()).isEmpty()) throw new IOException("Duplicate corpse visual equipment slot");
            visuals.set(visual.slot(), visual.stack());
        }
        Optional<ResolvableProfile> profile = tag.contains("Profile")
                ? Optional.of(decodeValue(ResolvableProfile.CODEC, tag.get("Profile"))) : Optional.empty();
        return new Entry(metadata.id(), metadata.owner(), metadata.ownerName(), metadata.dimension(), metadata.position(),
                metadata.created(), metadata.experience(), items, profile.orElse(null), metadata.safety(), visuals);
    }

    private Metadata decodeMetadata(CompoundTag tag) throws IOException {
        try {
            return new Metadata(UUID.fromString(tag.getString("Id").orElseThrow()), UUID.fromString(tag.getString("Owner").orElseThrow()), tag.getString("OwnerName").orElse(""),
                    Identifier.parse(tag.getString("Dimension").orElseThrow()),
                    new Vec3(tag.getDouble("X").orElseThrow(), tag.getDouble("Y").orElseThrow(), tag.getDouble("Z").orElseThrow()),
                    tag.getLong("Created").orElseThrow(), tag.getInt("Experience").orElseThrow(),
                    tag.contains("Safety") ? Optional.of(decodeValue(GlobalPos.CODEC, tag.get("Safety"))) : Optional.empty());
        } catch (RuntimeException exception) {
            throw new IOException("Invalid corpse metadata", exception);
        }
    }

    private <A> Tag encodeValue(com.mojang.serialization.Codec<A> codec, A value) throws IOException {
        DataResult<Tag> result = codec.encodeStart(ops(), value);
        return result.result().orElseThrow(() -> new IOException("Could not encode corpse data: " + result.error().map(e -> e.message()).orElse("unknown error")));
    }

    private <A> A decodeValue(com.mojang.serialization.Codec<A> codec, Tag value) throws IOException {
        DataResult<A> result = codec.parse(ops(), value);
        return result.result().orElseThrow(() -> new IOException("Could not decode corpse data: " + result.error().map(e -> e.message()).orElse("unknown error")));
    }

    private static List<ItemStack> copyItems(List<ItemStack> items) {
        List<ItemStack> copies = new ArrayList<>(items.size());
        for (ItemStack item : items) copies.add(item.copy());
        return List.copyOf(copies);
    }
}
