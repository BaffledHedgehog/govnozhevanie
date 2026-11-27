package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/** Let vanilla clients create and tick their own piston block entities for otherwise immovable lodestone. */
public final class PistonMotion {
    private PistonMotion() {}

    /** Runs before the native piston block event is broadcast, without modifying server blocks. */
    public static void prepare(ServerLevel level, List<BlockPos> moved) {
        for (BlockPos pos : moved) {
            if (!level.getBlockState(pos).is(Blocks.LODESTONE)) continue;
            var packet = new ClientboundBlockUpdatePacket(pos, Content.PISTON_LODESTONE_VISUAL.defaultBlockState());
            for (var player : level.getChunkSource().chunkMap.getPlayers(
                    new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4), false)) player.connection.send(packet);
        }
    }
}
