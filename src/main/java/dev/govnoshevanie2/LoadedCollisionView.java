package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/** Collision access that is restricted to chunks already resident in a ServerLevel. */
record LoadedCollisionView(ServerLevel level) implements CollisionGetter {
    private static final BlockState MISSING_BLOCK = Blocks.BEDROCK.defaultBlockState();

    static boolean isClear(ServerLevel level, Entity entity, AABB box) {
        AABB preflight = box.inflate(1.0);
        double volume=(Math.ceil(preflight.maxX)-Math.floor(preflight.minX))
                *(Math.ceil(preflight.maxY)-Math.floor(preflight.minY))
                *(Math.ceil(preflight.maxZ)-Math.floor(preflight.minZ));
        if(!Double.isFinite(volume)||volume>4096)return false;
        int minChunkX = (int) Math.floor(preflight.minX) >> 4;
        int maxChunkX = (int) Math.floor(preflight.maxX) >> 4;
        int minChunkZ = (int) Math.floor(preflight.minZ) >> 4;
        int maxChunkZ = (int) Math.floor(preflight.maxZ) >> 4;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (level.getChunkSource().getChunkNow(chunkX, chunkZ) == null) return false;
            }
        }
        return new LoadedCollisionView(level).noCollision(entity, box);
    }

    @Override
    public WorldBorder getWorldBorder() {
        return level.getWorldBorder();
    }

    @Override
    public BlockGetter getChunkForCollisions(int chunkX, int chunkZ) {
        return level.getChunkSource().getChunkNow(chunkX, chunkZ);
    }

    @Override
    public List<VoxelShape> getEntityCollisions(Entity entity, AABB box) {
        return level.getEntityCollisions(entity, box);
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        BlockGetter chunk = getChunkForCollisions(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockEntity(pos);
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        BlockGetter chunk = getChunkForCollisions(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? MISSING_BLOCK : chunk.getBlockState(pos);
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        BlockGetter chunk = getChunkForCollisions(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? Fluids.EMPTY.defaultFluidState() : chunk.getFluidState(pos);
    }

    @Override
    public int getHeight() {
        return level.getHeight();
    }

    @Override
    public int getMinY() {
        return level.getMinY();
    }
}
