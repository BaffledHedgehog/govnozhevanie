package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Nearby upper collision faces; attacks never load chunks or use an unrelated cave roof. */
final class AttackSurface {
    private AttackSurface() {}
    static Vec3 find(ServerLevel level, Vec3 at) {
        int x = (int) Math.floor(at.x), z = (int) Math.floor(at.z);
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null || !level.getWorldBorder().isWithinBounds(BlockPos.containing(at))) return null;
        double best = Double.POSITIVE_INFINITY, surface = Double.NaN;
        var pos = new BlockPos.MutableBlockPos();
        for (int y = Math.min(level.getMaxY() - 1, (int) Math.floor(at.y + 8));
             y >= Math.max(level.getMinY(), (int) Math.floor(at.y - 32)); y--) {
            pos.set(x, y, z);
            var state = chunk.getBlockState(pos);
            if (state.isAir() || !chunk.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()) continue;
            for (var box : state.getCollisionShape(level, pos).toAabbs()) {
                if (at.x - x < box.minX || at.x - x > box.maxX || at.z - z < box.minZ || at.z - z > box.maxZ) continue;
                double top = y + box.maxY, distance = Math.abs(top - at.y);
                if (distance < best) { best = distance; surface = top; }
            }
        }
        return Double.isNaN(surface) ? null : new Vec3(at.x, surface + .0001, at.z);
    }
}
