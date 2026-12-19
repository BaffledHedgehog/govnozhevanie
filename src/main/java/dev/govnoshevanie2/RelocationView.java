package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Read-only future state and discarded tick requests for native support/shape preflight. */
final class RelocationView implements net.minecraft.world.level.LevelReader, net.minecraft.world.level.ScheduledTickAccess {
    private final ServerLevel level;
    private final BlockPos source, destination;
    private final BlockState moved;
    boolean missing;
    RelocationView(ServerLevel level, BlockPos source, BlockPos destination, BlockState moved) {
        this.level = level; this.source = source; this.destination = destination; this.moved = moved;
    }
    public BlockState getBlockState(BlockPos pos) {
        if (pos.equals(source)) return Blocks.AIR.defaultBlockState();
        if (pos.equals(destination)) return moved;
        var chunk = getChunk(pos.getX() >> 4, pos.getZ() >> 4, null, false);
        return chunk == null ? Blocks.BEDROCK.defaultBlockState() : chunk.getBlockState(pos);
    }
    public net.minecraft.world.level.material.FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos pos) {
        if (pos.equals(source) || pos.equals(destination)) return null;
        var chunk = getChunk(pos.getX() >> 4, pos.getZ() >> 4, null, false);
        return chunk == null ? null : chunk.getBlockEntity(pos);
    }
    public net.minecraft.world.level.chunk.ChunkAccess getChunk(int x, int z, net.minecraft.world.level.chunk.status.ChunkStatus status, boolean create) {
        var chunk = level.getChunkSource().getChunkNow(x, z);
        if (chunk == null) missing = true;
        return chunk;
    }
    public boolean hasChunk(int x, int z) { return level.getChunkSource().getChunkNow(x, z) != null; }
    public int getHeight(net.minecraft.world.level.levelgen.Heightmap.Types type, int x, int z) {
        var chunk = getChunk(x >> 4, z >> 4, null, false);
        return chunk == null ? getMinY() : chunk.getHeight(type, x & 15, z & 15);
    }
    public net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getUncachedNoiseBiome(int x, int y, int z) {
        var chunk = getChunk(x >> 2, z >> 2, null, false);
        return chunk == null ? registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME)
                .getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS) : chunk.getNoiseBiome(x, y, z);
    }
    public net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getBiome(BlockPos pos) {
        return getUncachedNoiseBiome(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2);
    }
    public int getSkyDarken() { return level.getSkyDarken(); }
    public net.minecraft.world.level.biome.BiomeManager getBiomeManager() { return level.getBiomeManager(); }
    public boolean isClientSide() { return false; }
    public int getSeaLevel() { return level.getSeaLevel(); }
    public net.minecraft.world.level.dimension.DimensionType dimensionType() { return level.dimensionType(); }
    public net.minecraft.core.RegistryAccess registryAccess() { return level.registryAccess(); }
    public net.minecraft.world.flag.FeatureFlagSet enabledFeatures() { return level.enabledFeatures(); }
    public net.minecraft.world.attribute.EnvironmentAttributeReader environmentAttributes() { return level.environmentAttributes(); }
    public net.minecraft.world.level.lighting.LevelLightEngine getLightEngine() { return level.getLightEngine(); }
    public net.minecraft.world.level.border.WorldBorder getWorldBorder() { return level.getWorldBorder(); }
    public java.util.List<net.minecraft.world.phys.shapes.VoxelShape> getEntityCollisions(net.minecraft.world.entity.Entity entity, net.minecraft.world.phys.AABB box) {
        return level.getEntityCollisions(entity, box);
    }
    public <T> net.minecraft.world.ticks.ScheduledTick<T> createTick(BlockPos pos, T type, int delay, net.minecraft.world.ticks.TickPriority priority) {
        return new net.minecraft.world.ticks.ScheduledTick<>(type, pos, level.getGameTime() + delay, priority, 0);
    }
    public <T> net.minecraft.world.ticks.ScheduledTick<T> createTick(BlockPos pos, T type, int delay) {
        return createTick(pos, type, delay, net.minecraft.world.ticks.TickPriority.NORMAL);
    }
    public net.minecraft.world.ticks.LevelTickAccess<net.minecraft.world.level.block.Block> getBlockTicks() { return net.minecraft.world.ticks.BlackholeTickAccess.emptyLevelList(); }
    public net.minecraft.world.ticks.LevelTickAccess<net.minecraft.world.level.material.Fluid> getFluidTicks() { return net.minecraft.world.ticks.BlackholeTickAccess.emptyLevelList(); }
}
