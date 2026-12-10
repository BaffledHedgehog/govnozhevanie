package dev.govnoshevanie2;

import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import java.util.HashMap;
import java.util.Map;

/** Read-only palettes from native saved chunks, without integrating or generating a chunk. */
final class ChunkBlockSnapshots {
    private ChunkBlockSnapshots() {}
    static Map<Integer, PalettedContainer<BlockState>> decode(CompoundTag root, RegistryAccess registries) {
        var codec = PalettedContainerFactory.create(registries).blockStatesContainerCodec();
        var result = new HashMap<Integer, PalettedContainer<BlockState>>();
        var sections = root.getListOrEmpty("sections");
        for (int i = 0; i < sections.size(); i++) {
            var section = sections.getCompound(i).orElse(null); if (section == null) continue;
            var states = section.getCompound("block_states").orElse(null); if (states == null) continue;
            var decoded = codec.parse(NbtOps.INSTANCE, states).result().orElse(null);
            if (decoded == null) return null;
            result.put((int)section.getByteOr("Y", (byte)0), decoded);
        }
        return result;
    }
}
