package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Native grounded teleports, preflighted entirely against resident chunks. */
final class NexusTeleports {
    private NexusTeleports() {}

    static boolean grounded(ServerLevel level, LivingEntity entity, Vec3 requested) {
        if (entity.isRemoved() || entity.level() != level || !Double.isFinite(requested.x)
                || !Double.isFinite(requested.y) || !Double.isFinite(requested.z)) return false;
        Vec3 at = level.getWorldBorder().clampVec3ToBound(requested);
        // Avoid unbounded downward scans for saved effects with very large offsets.
        double startY = Math.min(at.y, level.getMaxY() - entity.getBbHeight());
        var cursor = BlockPos.containing(at.x, startY, at.z).mutable();
        if (!level.hasChunkAt(cursor)) return false;
        var view = new LoadedCollisionView(level);
        double landingY = startY;
        while (cursor.getY() > level.getMinY()) {
            cursor.move(Direction.DOWN);
            var support = view.getBlockState(cursor);
            if (support.is(BlockTags.ENTITIES_CAN_TELEPORT_TO)) {
                if (unsafe(support)) return false;
                var landing = new Vec3(at.x, landingY, at.z);
                var box = entity.getBoundingBox().move(landing.subtract(entity.position()));
                if (!level.getWorldBorder().isWithinBounds(box) || !LoadedCollisionView.isClear(level, entity, box)) return false;
                // In 26.3 this predicate rejects blocks; canOcclude() rejects normal ground.
                // Preflight covered the final footprint, including native collision/liquid queries.
                return entity.randomTeleport(at.x, startY, at.z, true, NexusTeleports::unsafe);
            }
            landingY--;
        }
        return false;
    }

    private static boolean unsafe(BlockState state) {
        return state.is(BlockTags.FIRE) || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.POWDER_SNOW);
    }
}
