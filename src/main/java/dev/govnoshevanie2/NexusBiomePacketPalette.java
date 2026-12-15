package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.NexusPalettedContainerAccess;
import dev.govnoshevanie2.mixin.NexusLevelSectionAccess;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Supplies private, current-registry biome sections while one chunk packet is encoded. */
public final class NexusBiomePacketPalette {
    private static final ThreadLocal<ArrayDeque<Snapshot>> ACTIVE = new ThreadLocal<>();

    private NexusBiomePacketPalette() {}

    public static Snapshot push(LevelChunk chunk) {
        Snapshot snapshot = prepare(chunk);
        if (snapshot == null) return null;
        ArrayDeque<Snapshot> stack = ACTIVE.get();
        if (stack == null) {
            stack = new ArrayDeque<>();
            ACTIVE.set(stack);
        }
        stack.push(snapshot);
        return snapshot;
    }

    public static LevelChunkSection[] packetSections(LevelChunk chunk) {
        ArrayDeque<Snapshot> stack = ACTIVE.get();
        if (stack != null && !stack.isEmpty() && stack.peek().chunk == chunk) {
            return stack.peek().sections;
        }
        return chunk.getSections();
    }

    public static void pop(LevelChunk chunk) {
        ArrayDeque<Snapshot> stack = ACTIVE.get();
        if (stack == null || stack.isEmpty() || stack.peek().chunk != chunk) return;
        stack.pop();
        if (stack.isEmpty()) ACTIVE.remove();
    }

    private static Snapshot prepare(LevelChunk chunk) {
        LevelChunkSection[] originals = chunk.getSections();
        if (!(chunk.getLevel() instanceof ServerLevel level)
                || NexusRegistries.version(level.getServer()) == 0L) return null;

        var currentAccess = level.getServer().registryAccess();
        var currentBiomes = currentAccess.lookupOrThrow(Registries.BIOME);
        int currentBits = bitWidth(currentBiomes.asHolderIdMap().size());
        int levelBits = bitWidth(level.registryAccess().lookupOrThrow(Registries.BIOME).asHolderIdMap().size());
        if (levelBits >= currentBits) return null;
        PalettedContainerFactory factory = null;
        Holder<?>[] distinct = null;
        LevelChunkSection[] packetSections = originals;

        for (int sectionIndex = 0; sectionIndex < originals.length; sectionIndex++) {
            LevelChunkSection section = originals[sectionIndex];
            var source = section.getBiomes();
            if (!(source instanceof PalettedContainer<?> sourceContainer)) continue;
            var sourceStrategy = ((NexusPalettedContainerAccess<?>) sourceContainer).nexus$strategy();
            if (bitWidth(sourceStrategy.globalMap().size()) >= currentBits) continue;

            if (distinct == null) distinct = new Holder<?>[9];
            if (!hasMoreThanEight(source, distinct)) continue;

            if (factory == null) factory = PalettedContainerFactory.create(currentAccess);
            PalettedContainer<Holder<Biome>> packed = factory.createForBiomes();
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 4; z++) {
                    for (int x = 0; x < 4; x++) {
                        Holder<Biome> oldHolder = source.get(x, y, z);
                        var key = oldHolder.unwrapKey().orElseThrow();
                        Holder<Biome> currentHolder = currentBiomes.get(key).orElseThrow();
                        packed.set(x, y, z, currentHolder);
                    }
                }
            }

            if (packetSections == originals) packetSections = originals.clone();
            // Native copy constructor clones containers and copies counts without scanning 4096 blocks.
            LevelChunkSection copy = NexusLevelSectionAccess.nexus$copy(section);
            ((NexusLevelSectionAccess) copy).nexus$setBiomes(packed);
            packetSections[sectionIndex] = copy;
        }

        return packetSections == originals ? null : new Snapshot(chunk, packetSections);
    }

    private static boolean hasMoreThanEight(net.minecraft.world.level.chunk.PalettedContainerRO<Holder<Biome>> container,
                                            Holder<?>[] distinct) {
        int count = 0;
        for (int y = 0; y < 4; y++) {
            for (int z = 0; z < 4; z++) {
                for (int x = 0; x < 4; x++) {
                    Holder<Biome> holder = container.get(x, y, z);
                    boolean found = false;
                    for (int i = 0; i < count; i++) {
                        if (distinct[i].equals(holder)) {
                            found = true;
                            break;
                        }
                    }
                    if (!found) {
                        if (count == 8) return true;
                        distinct[count++] = holder;
                    }
                }
            }
        }
        return false;
    }

    private static int bitWidth(int size) {
        return size <= 1 ? 0 : Integer.SIZE - Integer.numberOfLeadingZeros(size - 1);
    }

    public static final class Snapshot {
        private final LevelChunk chunk;
        private final LevelChunkSection[] sections;

        private Snapshot(LevelChunk chunk, LevelChunkSection[] sections) {
            this.chunk = chunk;
            this.sections = sections;
        }
    }
}
