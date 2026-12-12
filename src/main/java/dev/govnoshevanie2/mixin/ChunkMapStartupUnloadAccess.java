package dev.govnoshevanie2.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only view used to bound prewarm's outstanding native chunk unload saves. */
@Mixin(ChunkMap.class)
public interface ChunkMapStartupUnloadAccess {
    @Accessor("pendingUnloads")
    Long2ObjectLinkedOpenHashMap<ChunkHolder> gv2$pendingUnloads();
}
