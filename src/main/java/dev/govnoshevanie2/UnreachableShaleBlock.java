package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.util.valueproviders.UniformInt;

/** Moves a short distance after mining starts, while still allowing an immediate break to win. */
public final class UnreachableShaleBlock extends TexturedBlock {
    private static final int TELEPORT_RADIUS = 20;

    public UnreachableShaleBlock(Properties properties) {
        super(properties, "unreachable_shale");
    }

    @Override protected void spawnAfterBreak(BlockState state, ServerLevel level, BlockPos pos,
                                              ItemStack tool, boolean dropExperience) {
        super.spawnAfterBreak(state, level, pos, tool, dropExperience);
        if (dropExperience) tryDropExperience(level, pos, tool, UniformInt.of(3, 7));
    }

    @Override public void attack(BlockState state, Level level, BlockPos pos, Player player) {
        if (level instanceof ServerLevel serverLevel && state.is(this)) beginMining(serverLevel, pos);
    }

    public void beginMining(ServerLevel level, BlockPos pos) {
        level.scheduleTick(pos.immutable(), this, 3);
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.is(this)) return;
        teleport(level, pos, random);
    }

    /** A piston attempt is consumed by the resolver hook and teleports the block immediately. */
    public static boolean handlePistonAttempt(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel)) return false;
        BlockState state = serverLevel.getBlockState(pos);
        return state.getBlock() instanceof UnreachableShaleBlock shale && shale.teleport(serverLevel, pos, serverLevel.getRandom());
    }

    private boolean teleport(ServerLevel level, BlockPos source, RandomSource random) {
        if (!level.getBlockState(source).is(this)) return false;
        boolean natural = OreOrigins.isNatural(level, source, level.getBlockState(source));
        BlockPos destination = randomLoadedEndStone(level, source, random);
        if (destination == null) destination = findLoadedEndStone(level, source, random);
        if (destination == null || !level.getBlockState(destination).is(Blocks.END_STONE)) return false;
        if (!level.setBlock(destination, defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) return false;
        if (!level.setBlock(source, Blocks.END_STONE.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) {
            level.setBlock(destination, Blocks.END_STONE.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            if (natural) OreOrigins.markNatural(level, source);
            return false;
        }
        if (natural) OreOrigins.markNatural(level, destination);
        else OreOrigins.markPlaced(level, destination);
        playTeleport(level, source);
        playTeleport(level, destination);
        return true;
    }

    private static BlockPos randomLoadedEndStone(ServerLevel level, BlockPos source, RandomSource random) {
        BlockPos.MutableBlockPos target = new BlockPos.MutableBlockPos();
        for (int attempt = 0; attempt < 160; attempt++) {
            int dx = random.nextInt(TELEPORT_RADIUS * 2 + 1) - TELEPORT_RADIUS;
            int dy = random.nextInt(TELEPORT_RADIUS * 2 + 1) - TELEPORT_RADIUS;
            int dz = random.nextInt(TELEPORT_RADIUS * 2 + 1) - TELEPORT_RADIUS;
            if (dx * dx + dy * dy + dz * dz > TELEPORT_RADIUS * TELEPORT_RADIUS
                    || (dx == 0 && dy == 0 && dz == 0)) continue;
            target.set(source.getX() + dx, source.getY() + dy, source.getZ() + dz);
            if (level.isOutsideBuildHeight(target) || !level.getWorldBorder().isWithinBounds(target)) continue;
            var chunk = level.getChunkSource().getChunkNow(target.getX() >> 4, target.getZ() >> 4);
            if (chunk != null && chunk.getBlockState(target).is(Blocks.END_STONE)) return target.immutable();
        }
        return null;
    }

    /** Bounded scan fallback: at most the loaded chunks intersecting a 41-cube radius. */
    private static BlockPos findLoadedEndStone(ServerLevel level, BlockPos source, RandomSource random) {
        int minChunkX = (source.getX() - TELEPORT_RADIUS) >> 4;
        int maxChunkX = (source.getX() + TELEPORT_RADIUS) >> 4;
        int minChunkZ = (source.getZ() - TELEPORT_RADIUS) >> 4;
        int maxChunkZ = (source.getZ() + TELEPORT_RADIUS) >> 4;
        int minY = Math.max(level.getMinY(), source.getY() - TELEPORT_RADIUS);
        int maxY = Math.min(level.getMaxY(), source.getY() + TELEPORT_RADIUS);
        int seen = 0;
        BlockPos chosen = null;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                var chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) continue;
                int firstSection = Math.max(0, (minY - chunk.getMinY()) >> 4);
                int lastSection = Math.min(chunk.getSections().length - 1, (maxY - chunk.getMinY()) >> 4);
                int minX = Math.max(source.getX() - TELEPORT_RADIUS, chunkX << 4);
                int maxX = Math.min(source.getX() + TELEPORT_RADIUS, (chunkX << 4) + 15);
                int minZ = Math.max(source.getZ() - TELEPORT_RADIUS, chunkZ << 4);
                int maxZ = Math.min(source.getZ() + TELEPORT_RADIUS, (chunkZ << 4) + 15);
                for (int sectionIndex = firstSection; sectionIndex <= lastSection; sectionIndex++) {
                    var section = chunk.getSections()[sectionIndex];
                    if (section == null || !section.maybeHas(state -> state.is(Blocks.END_STONE))) continue;
                    int sectionMinY = chunk.getMinY() + sectionIndex * 16;
                    int yStart = Math.max(minY, sectionMinY);
                    int yEnd = Math.min(maxY, sectionMinY + 15);
                    for (int y = yStart; y <= yEnd; y++) {
                        for (int z = minZ; z <= maxZ; z++) {
                            for (int x = minX; x <= maxX; x++) {
                                int dx = x - source.getX(), dy = y - source.getY(), dz = z - source.getZ();
                                if (dx * dx + dy * dy + dz * dz > TELEPORT_RADIUS * TELEPORT_RADIUS
                                        || (dx == 0 && dy == 0 && dz == 0)) continue;
                                probe.set(x, y, z);
                                if (!section.getBlockState(x & 15, y - sectionMinY, z & 15).is(Blocks.END_STONE)
                                        || !level.getWorldBorder().isWithinBounds(probe)) continue;
                                seen++;
                                if (random.nextInt(seen) == 0) chosen = probe.immutable();
                            }
                        }
                    }
                }
            }
        }
        return chosen;
    }

    private static void playTeleport(ServerLevel level, BlockPos pos) {
        level.playSound(null, pos, SoundEvents.ENDERMAN_TELEPORT, SoundSource.BLOCKS, 1.0F, 1.0F);
        level.gameEvent(null,net.minecraft.world.level.gameevent.GameEvent.TELEPORT,pos);
        level.sendParticles(ParticleTypes.PORTAL, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                24, 0.45, 0.45, 0.45, 0.25);
    }
}
