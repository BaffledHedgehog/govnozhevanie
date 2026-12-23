package dev.govnoshevanie2;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StreamTagVisitor;
import net.minecraft.nbt.TagType;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.nbt.visitors.SkipAll;
import net.minecraft.nbt.visitors.SkipFields;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.PushbackInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;

/** Load the oversized, provably heartless legacy cache without constructing its millions of tags. */
final class CopperSavedDataRecovery {
    private static final long MIN_COMPRESSED_BYTES = 2L * 1024 * 1024;

    private CopperSavedDataRecovery() {}

    static void prepare(ServerLevel level) {
        var dataFolder = DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT)).resolve("data");
        var path = Govnoshevanie2.id("copper_networks").withSuffix(".dat").resolveAgainst(dataFolder);
        try {
            if (!Files.isRegularFile(path) || Files.size(path) < MIN_COMPRESSED_BYTES) return;
            var data = readHeartless(path, level);
            if (data != null) {
                level.getDataStorage().set(CopperData.TYPE, data);
                data.setDirty(); // Ordinary native saved-data persistence owns the eventual write.
                System.getLogger(Govnoshevanie2.ID).log(System.Logger.Level.INFO,
                        "Discarded oversized heartless copper topology cache in " + level.dimension().identifier());
            }
        } catch (IOException failure) {
            // Keep the original file untouched; do not silently replace unreadable
            // saved machine states with a new empty data object.
            throw new IllegalStateException("Cannot inspect saved copper topology " + path, failure);
        }
    }

    static CopperData readHeartless(Path path, ServerLevel level) throws IOException {
        var scan = new HeartScan();
        parse(path, scan);
        if (!scan.provenHeartless()) return null;
        var remaining = new SkipFields(new FieldSelector("data", ListTag.TYPE, "nodes"),
                new FieldSelector("data", ListTag.TYPE, "tickets"));
        parse(path, remaining);
        if (!(remaining.getResult() instanceof CompoundTag root)) throw new IOException("Copper saved-data root is not a compound");
        // Match SavedDataStorage's LEVEL datafix and registry-aware codec path.
        root = DataFixTypes.LEVEL.updateToCurrentVersion(level.getServer().getFixerUpper(), root, root.getIntOr("DataVersion", 1343));
        return CopperData.CODEC.parse(level.registryAccess().createSerializationContext(NbtOps.INSTANCE), root.get("data"))
                .getOrThrow(message -> new IOException("Cannot decode preserved copper machine data: " + message));
    }

    private static void parse(Path path, StreamTagVisitor visitor) throws IOException {
        // SavedDataStorage accepts both native gzip saves and old uncompressed NBT.
        try (var input = new PushbackInputStream(new BufferedInputStream(Files.newInputStream(path)), 2)) {
            int first = input.read(), second = input.read();
            if (second >= 0) input.unread(second);
            if (first >= 0) input.unread(first);
            if (first == 0x1f && second == 0x8b) NbtIo.parseCompressed(input, visitor, NbtAccounter.unlimitedHeap());
            else NbtIo.parse(new DataInputStream(input), visitor, NbtAccounter.unlimitedHeap());
        }
    }

    private enum Scope { ROOT, DATA, NODES, NODE }

    private static final class HeartScan implements SkipAll {
        private final ArrayDeque<Scope> scopes = new ArrayDeque<>();
        private int nodes = -1, records, flags;
        private boolean readingFlag, hasHeart, unsafe;

        boolean provenHeartless() { return !unsafe && !hasHeart && nodes >= 0 && records == nodes && flags == nodes; }

        @Override public ValueResult visitRootEntry(TagType<?> type) {
            if (type != CompoundTag.TYPE) { unsafe = true; return ValueResult.HALT; }
            scopes.push(Scope.ROOT);
            return ValueResult.CONTINUE;
        }

        @Override public EntryResult visitEntry(TagType<?> type) { return EntryResult.ENTER; }

        @Override public EntryResult visitEntry(TagType<?> type, String name) {
            var scope = scopes.peek();
            if (scope == Scope.ROOT && name.equals("data") && type == CompoundTag.TYPE) {
                scopes.push(Scope.DATA); return EntryResult.ENTER;
            }
            if (scope == Scope.DATA && name.equals("nodes") && type == ListTag.TYPE) {
                if (nodes >= 0) unsafe = true;
                scopes.push(Scope.NODES); return EntryResult.ENTER;
            }
            if (scope == Scope.NODE && name.equals("flags")) {
                if (type != IntTag.TYPE) { unsafe = true; return EntryResult.SKIP; }
                readingFlag = true; return EntryResult.ENTER;
            }
            return EntryResult.SKIP;
        }

        @Override public ValueResult visitList(TagType<?> type, int length) {
            if (scopes.peek() != Scope.NODES || type != CompoundTag.TYPE) { unsafe = true; return ValueResult.HALT; }
            nodes = length;
            return ValueResult.CONTINUE;
        }

        @Override public EntryResult visitElement(TagType<?> type, int index) {
            if (scopes.peek() != Scope.NODES || type != CompoundTag.TYPE) { unsafe = true; return EntryResult.HALT; }
            scopes.push(Scope.NODE); records++;
            return EntryResult.ENTER;
        }

        @Override public ValueResult visit(int value) {
            if (readingFlag && scopes.peek() == Scope.NODE) {
                readingFlag = false; flags++;
                if ((value & CopperNetworks.HEART) != 0) { hasHeart = true; return ValueResult.HALT; }
            }
            return ValueResult.CONTINUE;
        }

        @Override public ValueResult visitContainerEnd() {
            scopes.pop();
            return ValueResult.CONTINUE;
        }
    }
}
