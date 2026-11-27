package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Rare random-tick swaps. No scheduled work, chunk loads or retained world state. */
public final class OreMovement {
    public static final TagKey<Block> HOST_BLOCKS = TagKey.create(Registries.BLOCK,
            Govnoshevanie2.id("serenotenous_ore_hosts"));
    public static final int CHANCE_DENOMINATOR = 64;
    private static final Direction[] FACES = Direction.values();
    private static final int SWAP_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private OreMovement() {}

    public static boolean isHost(BlockState state) {
        return isHost(state, HOST_BLOCKS);
    }

    private static boolean isHost(BlockState state, TagKey<Block> hosts) {
        return state.is(hosts) && !state.is(BlockTags.AIR) && !state.hasBlockEntity();
    }

    public static void randomTick(BlockState ore, ServerLevel level, BlockPos origin, RandomSource random,
                                  TagKey<Block> hosts) {
        // The common path does not allocate positions or inspect any neighbours.
        if (random.nextInt(CHANCE_DENOMINATOR) != 0) return;
        var target = new BlockPos.MutableBlockPos();
        var probe = new BlockPos.MutableBlockPos();
        int available = 0, exposed = 0;
        for (int i = 0; i < FACES.length; i++) {
            target.setWithOffset(origin, FACES[i]);
            BlockState state = loadedState(level, target);
            if (state == null || !isHost(state, hosts)) continue;
            available |= 1 << i;
            if (touchesAir(level, target, probe)) exposed |= 1 << i;
        }
        int candidates = NeighborSelection.candidates(available, exposed,
                exposed == 0 && available != 0 && touchesAir(level, origin, probe));
        if (candidates == 0) return;
        target.setWithOffset(origin, FACES[NeighborSelection.direction(candidates,
                random.nextInt(Integer.bitCount(candidates)))]);
        BlockState host = loadedState(level, target);
        // Stone-family cubes keep their shape. Vanilla neighbour shape callbacks would
        // read unloaded neighbours at chunk edges; update the clients without that work.
        // A failed second write restores the first: never duplicate or delete ore.
        if (host == null) return;
        boolean natural = OreOrigins.isNatural(level, origin, ore);
        if (!level.setBlock(target, ore, SWAP_FLAGS)) return;
        if (!level.setBlock(origin, host, SWAP_FLAGS)) {
            level.setBlock(target, host, SWAP_FLAGS);
            if (natural) OreOrigins.markNatural(level, origin);
            return;
        }
        if (natural) OreOrigins.markNatural(level, target);
        else OreOrigins.markPlaced(level, target);
    }

    private static boolean touchesAir(ServerLevel level, BlockPos pos, BlockPos.MutableBlockPos probe) {
        for (Direction face : FACES) {
            probe.setWithOffset(pos, face);
            BlockState state = loadedState(level, probe);
            if (state != null && state.is(BlockTags.AIR)) return true;
        }
        return false;
    }

    private static BlockState loadedState(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) return null;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockState(pos);
    }
}
