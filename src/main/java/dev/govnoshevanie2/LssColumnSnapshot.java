package dev.govnoshevanie2;

import dev.vox.lss.common.processing.LoadedColumnData;
import dev.vox.lss.common.wire.NativeToV20Translator;
import dev.vox.lss.compat.AntiXrayCompat;
import dev.vox.lss.networking.server.IdentityTables;
import dev.vox.lss.networking.server.XrayMaskFilter;
import dev.vox.lss.networking.server.XrayMaskManager;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Objects;
import java.util.function.IntFunction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;

/** Immutable, main-thread capture of one loaded LSS column for worker-side encoding. */
public final class LssColumnSnapshot {
    private static final long SECTION_RETAINED_CHARGE = 48L * 1024;
    private static final long BASE_RETAINED_CHARGE = 4096;
    private static final int INITIAL_BUFFER_BYTES = 64 * 1024;
    private record Metadata(RegistryAccess registry, PalettedContainerFactory factory,
                            int biomeCount, IntFunction<String> identities) {}
    private static Metadata metadata; // MAIN only, one bounded registry context.

    private record Section(int sectionY, LevelChunkSection copy,
                           DataLayer blockLight, DataLayer skyLight,
                           boolean content) {}

    private final int chunkX;
    private final int chunkZ;
    private final Thread captureThread;
    private final Section[] sections;
    private final XrayMaskFilter.MaskSet mask;
    private final XrayMaskManager.MaskEntry maskEntry;
    private final PalettedContainerFactory maskFactory;
    private final IntFunction<String> biomeIdentity;
    private final long retainedBytes;

    private LssColumnSnapshot(int chunkX, int chunkZ, Thread captureThread, Section[] sections,
                              XrayMaskManager.MaskEntry maskEntry,
                              PalettedContainerFactory maskFactory,
                              IntFunction<String> biomeIdentity, long retainedBytes) {
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.captureThread = captureThread;
        this.sections = sections;
        this.maskEntry = maskEntry;
        this.mask = maskEntry == null ? null : maskEntry.mask();
        this.maskFactory = maskFactory;
        this.biomeIdentity = biomeIdentity;
        this.retainedBytes = retainedBytes;
    }

    /** Capture live chunk and light data on its owning server thread. */
    public static LssColumnSnapshot capture(ServerLevel level, LevelChunk chunk, int cx, int cz) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(chunk, "chunk");
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException("LSS column capture must run on the server thread");
        }
        if (chunk.getPos().x() != cx || chunk.getPos().z() != cz) {
            throw new IllegalArgumentException("chunk coordinates do not match the capture request");
        }

        var sourceSections = chunk.getSections();
        int minSectionY = level.getMinSectionY();
        var lightEngine = level.getLightEngine();
        var blockLights = lightEngine.getLayerListener(LightLayer.BLOCK);
        var skyLights = lightEngine.getLayerListener(LightLayer.SKY);
        var captured = new ArrayList<Section>(sourceSections.length);
        for (int i = 0; i < sourceSections.length; i++) {
            LevelChunkSection source = sourceSections[i];
            if (source == null) continue;
            int sectionY = minSectionY + i;
            var pos = SectionPos.of(cx, sectionY, cz);
            DataLayer block = copyLayer(blockLights.getDataLayerData(pos));
            DataLayer sky = copyLayer(skyLights.getDataLayerData(pos));
            LevelChunkSection sectionCopy = source.copy();
            captured.add(new Section(sectionY, sectionCopy, block, sky,
                    !sectionCopy.hasOnlyAir()));
        }

        XrayMaskManager.MaskEntry maskEntry = XrayMaskManager.entryForActive(level);
        Metadata context = metadataFor(level.registryAccess());
        PalettedContainerFactory factory = maskEntry == null ? null : context.factory();
        IntFunction<String> biomeIdentity = context.identities();
        Section[] rows = captured.toArray(Section[]::new);
        long charge = Math.addExact(BASE_RETAINED_CHARGE,
                Math.multiplyExact((long) rows.length, SECTION_RETAINED_CHARGE));
        return new LssColumnSnapshot(cx, cz, Thread.currentThread(), rows, maskEntry,
                factory, biomeIdentity, charge);
    }

    private static Metadata metadataFor(RegistryAccess registry) {
        Metadata previous = metadata;
        if (previous != null && previous.registry() == registry
                && previous.factory().biomeStrategy().globalMap().size() == previous.biomeCount()) return previous;
        var factory = PalettedContainerFactory.create(registry);
        var ids = factory.biomeStrategy().globalMap();
        String[] identities = new String[ids.size()];
        for (int id=0;id<identities.length;id++) {
            var holder = ids.byId(id);
            var key = holder == null ? null : holder.unwrapKey().orElse(null);
            if (key == null) throw new IllegalStateException("LSS biome has no registry key: " + id);
            identities[id] = key.identifier().toString();
            dev.vox.lss.common.wire.IdentityCodec.validate(identities[id]);
        }
        metadata = new Metadata(registry, factory, identities.length,
                id -> id >= 0 && id < identities.length ? identities[id] : null);
        return metadata;
    }

    public static void clearMetadata() { metadata = null; }

    private static DataLayer copyLayer(DataLayer layer) {
        return layer == null ? null : layer.copy();
    }

    /** Conservative memory charge for queue admission; arithmetic is checked. */
    public long retainedBytes() {
        return this.retainedBytes;
    }

    /** Encode only from this detached snapshot; no world, chunk, or live registry access. */
    public LoadedColumnData encode() {
        if (Thread.currentThread() == this.captureThread) {
            throw new IllegalStateException("LSS column encoding must run off the server thread");
        }
        byte[] nativeBody = AntiXrayCompat.callSerializing(this::encodeNativeBody);
        if (nativeBody.length == 0) {
            return new LoadedColumnData(this.chunkX, this.chunkZ, null, 0);
        }
        byte[] translated = NativeToV20Translator.translate(nativeBody,
                IdentityTables::blockIdentityFor, this.biomeIdentity);
        return new LoadedColumnData(this.chunkX, this.chunkZ, translated, translated.length);
    }

    private byte[] encodeNativeBody() {
        int minContent = Integer.MAX_VALUE;
        int maxContent = Integer.MIN_VALUE;
        for (Section row : this.sections) {
            if (row.content()) {
                minContent = Math.min(minContent, row.sectionY());
                maxContent = Math.max(maxContent, row.sectionY());
            }
        }
        boolean noContent = minContent == Integer.MAX_VALUE;
        int lo = minContent - 1;
        int hi = maxContent + 1;
        var included = new ArrayList<Section>(this.sections.length);
        for (Section row : this.sections) {
            boolean hasBlock = hasNonZero(row.blockLight());
            boolean hasSky = hasNonZero(row.skyLight());
            boolean onlyAir = !row.content();
            if (onlyAir && !hasBlock && !hasSky) continue;
            if (onlyAir && !hasBlock
                    && (noContent || row.sectionY() < lo || row.sectionY() > hi)) continue;
            included.add(row);
        }
        if (included.isEmpty()) return new byte[0];

        ByteBuf heap = Unpooled.buffer(INITIAL_BUFFER_BYTES);
        try {
            FriendlyByteBuf out = new FriendlyByteBuf(heap);
            out.writeVarInt(included.size());
            for (Section row : included) {
                LevelChunkSection section = row.copy();
                if (this.maskEntry != null) {
                    int[] replaced = new int[1];
                    var original = section;
                    section = XrayMaskFilter.mask(section, row.sectionY(), this.mask,
                            this.maskEntry.kind(), this.maskFactory, replaced);
                    if (section != original && replaced[0] > 0) {
                        var manager = XrayMaskManager.current();
                        if (manager != null) manager.countMaskedSection();
                    }
                }
                out.writeByte(row.sectionY());
                section.write(out);
                boolean hasBlock = hasNonZero(row.blockLight());
                out.writeBoolean(hasBlock);
                if (hasBlock) out.writeBytes(row.blockLight().getData());
                boolean hasSky = hasNonZero(row.skyLight());
                out.writeBoolean(hasSky);
                if (hasSky) out.writeBytes(row.skyLight().getData());
            }
            byte[] result = new byte[heap.readableBytes()];
            heap.readBytes(result);
            return result;
        } finally {
            heap.release();
        }
    }

    private static boolean hasNonZero(DataLayer layer) {
        if (layer == null) return false;
        for (byte value : layer.getData()) if (value != 0) return true;
        return false;
    }
}
