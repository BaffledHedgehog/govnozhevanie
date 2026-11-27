package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Lazily built index of ore positions belonging to one loaded chunk. */
public final class OreIndex {
    private static final AttachmentType<OreIndex> ATTACHMENT = AttachmentRegistry.create(
            Govnoshevanie2.id("ore_index"));

    final LongOpenHashSet positions = new LongOpenHashSet();

    private OreIndex(LevelChunk chunk) {
        var sections = chunk.getSections();
        int minX = chunk.getPos().getMinBlockX();
        int minY = chunk.getMinY();
        int minZ = chunk.getPos().getMinBlockZ();

        for (int sectionIndex = 0; sectionIndex < sections.length; sectionIndex++) {
            LevelChunkSection section = sections[sectionIndex];
            if (section == null || !section.maybeHas(state -> state.is(Content.ORE))) continue;

            int sectionY = minY + sectionIndex * 16;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (section.getBlockState(x, y, z).is(Content.ORE)) {
                            positions.add(BlockPos.asLong(minX + x, sectionY + y, minZ + z));
                        }
                    }
                }
            }
        }
    }

    public static OreIndex get(LevelChunk chunk) {
        return ((AttachmentTarget) chunk).getAttachedOrCreate(ATTACHMENT, () -> new OreIndex(chunk));
    }

    public static void changed(LevelChunk chunk, BlockPos pos,
                               net.minecraft.world.level.block.state.BlockState oldState,
                               net.minecraft.world.level.block.state.BlockState newState) {
        if (!(chunk.getLevel() instanceof net.minecraft.server.level.ServerLevel level)
                || !level.getServer().isSameThread()) return;
        if (oldState == null) return;

        boolean wasOre = oldState.is(Content.ORE);
        boolean isOre = newState != null && newState.is(Content.ORE);
        if (wasOre == isOre) return;

        OreIndex index = ((AttachmentTarget) chunk).getAttached(ATTACHMENT);
        if (index == null) return;
        long packedPos = pos.asLong();
        if (isOre) index.positions.add(packedPos);
        else index.positions.remove(packedPos);
    }
}
