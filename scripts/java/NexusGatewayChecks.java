package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.EndGatewayFeature;
import net.minecraft.world.phys.Vec3;
import java.util.LinkedHashMap;
import java.util.List;

/** Native placement and legacy frame repair, with exact fixture-cell restoration. */
final class NexusGatewayChecks {
    static void run(ServerLevel level, Vec3 at, List<String> checks) {
        var source = BlockPos.containing(at);
        var center = new BlockPos((source.getX() & ~15) + 8,
                Math.min(level.getMaxY() - 4, Math.max(level.getMinY() + 4, source.getY() + 8)),
                (source.getZ() & ~15) + 8);
        var original = new LinkedHashMap<BlockPos, BlockState>();
        for (int dy = -2; dy <= 2; dy++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            var pos = center.offset(dx, dy, dz);
            require(level.getBlockEntity(pos) == null, "gateway fixture footprint contains a block entity");
            original.put(pos, level.getBlockState(pos));
        }
        try {
            var feature = EndGatewayFeature.delayedExitSearch();
            require(feature.place(level, level.getChunkSource().getGenerator(), level.getRandom(), center), "native gateway feature placement failed");
            require(level.getBlockState(center).is(Blocks.END_GATEWAY), "native gateway center lost");
            var expected = NexusProfile.isNexus(level.dimension()) ? Content.DAY_SKY_BLOCK : Blocks.BEDROCK;
            int frames = 0;
            for (var entry : original.entrySet()) {
                var pos = entry.getKey();
                if (!NexusGateways.frameOffset(pos.getX()-center.getX(), pos.getY()-center.getY(), pos.getZ()-center.getZ())) continue;
                frames++;
                require(level.getBlockState(pos).is(expected), "native gateway feature used the wrong frame material");
                level.setBlock(pos, Blocks.BEDROCK.defaultBlockState(), 3);
            }
            require(frames == 12, "native gateway frame footprint changed");
            var playerEdit = center.above();
            level.setBlock(playerEdit, Blocks.OBSIDIAN.defaultBlockState(), 3);
            var unrelated = center.offset(1, 0, 1);
            level.setBlock(unrelated, Blocks.BEDROCK.defaultBlockState(), 3);
            require(NexusGateways.repairLoadedFrame(level, center), "loaded gateway repair deferred unexpectedly");
            require(level.getBlockState(playerEdit).is(Blocks.OBSIDIAN), "gateway repair overwrote a player edit");
            require(level.getBlockState(unrelated).is(Blocks.BEDROCK), "gateway repair modified an unrelated bedrock cell");
            for (var entry : original.entrySet()) {
                var pos = entry.getKey();
                if (pos.equals(playerEdit) || !NexusGateways.frameOffset(pos.getX()-center.getX(), pos.getY()-center.getY(), pos.getZ()-center.getZ())) continue;
                require(level.getBlockState(pos).is(expected), "legacy frame repair material/ordinary-world isolation failed");
            }
            checks.add("native gateway placement uses Nexus sky/ordinary bedrock; legacy exact-frame repair preserves player edits and unrelated bedrock");
        } finally {
            for (var entry : original.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        }
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
