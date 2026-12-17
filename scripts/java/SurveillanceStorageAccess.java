package dev.govnoshevanie2.fixture;

import dev.govnoshevanie2.SurveillanceCameras;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.LinkedHashMap;
import java.util.Map;

@Mixin(SurveillanceCameras.class)
public interface SurveillanceStorageAccess {
    @Accessor("STORAGE_LOADS")
    static Map<ServerLevel, LinkedHashMap<Long, LevelChunk>> pending() { throw new AssertionError(); }
}
