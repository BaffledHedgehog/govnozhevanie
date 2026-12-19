package dev.govnoshevanie2.barrelrefreshprobe.mixin;

import dev.govnoshevanie2.LinkedBarrels;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.Map;
import java.util.Set;

@Mixin(LinkedBarrels.class)
public interface LinkedBarrelRefreshAccess {
    @Accessor("OUTPUT_REFRESH")
    static Map<ServerLevel, Set<BlockPos>> pending() { throw new AssertionError(); }
}
