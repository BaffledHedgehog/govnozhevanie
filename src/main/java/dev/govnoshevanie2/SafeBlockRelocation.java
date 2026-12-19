package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.ticks.ScheduledTick;
import java.util.List;

/** Preflighted single-cell relocation; unsafe structures stay intact instead of shedding drops. */
final class SafeBlockRelocation {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_MOVE_BY_PISTON;
    private SafeBlockRelocation() {}

    static boolean move(ServerLevel level, BlockPos source, Direction direction) {
        BlockPos destination = source.relative(direction);
        if (!loaded(level, source) || !loaded(level, destination)) return false;
        BlockState state = level.getBlockState(source);
        if (state.isAir() || state.getDestroySpeed(level, source) < 0
                || state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock
                || !level.getBlockState(destination).isAir()) return false;
        // Moving one half would destroy the other. Likewise, these machines own position-indexed
        // operations that cannot be safely transferred by a block-entity snapshot alone.
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                || state.getBlock() instanceof net.minecraft.world.level.block.BedBlock
                || state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                || state.is(Blocks.MOVING_PISTON) || state.hasProperty(BlockStateProperties.EXTENDED)
                    && state.getValue(BlockStateProperties.EXTENDED)
                || state.is(Content.CIRCULAR_SAW) || state.is(Content.MINER_CORE)
                || state.is(Content.PHANTOM_MINER_CORE) || state.is(Content.CARTOGRAPHIC_SCANNER)) return false;
        for (BlockPos pos : BlockPos.betweenClosed(source.getX() - 2, source.getY() - 2, source.getZ() - 2,
                source.getX() + 2, source.getY() + 2, source.getZ() + 2))
            if (!level.isOutsideBuildHeight(pos) && !PistonChunkGuard.isLoaded(level, pos)) return false;
        var future = new RelocationView(level, source, destination, state);
        if (!state.canSurvive(future, destination)) return false;
        for (BlockPos changed : List.of(source, destination)) for (Direction side : Direction.values()) {
            BlockPos neighbor = changed.relative(side);
            if (neighbor.equals(source) || neighbor.equals(destination)) continue;
            BlockState before = future.getBlockState(neighbor);
            if (before.isAir()) continue;
            if (!before.canSurvive(future, neighbor)
                    || before.updateShape(future, future, neighbor, side.getOpposite(), changed,
                        future.getBlockState(changed), level.getRandom()).isAir()) return false;
        }
        if (future.missing) return false;
        var existing = level.getBlockEntity(source);
        if (state.hasBlockEntity() != (existing != null)) return false;
        if (existing instanceof ElapsedMachine machine) machine.catchUpBeforeInteraction();
        if (existing != null) {
            for (var player : level.players()) if (player.containerMenu != player.inventoryMenu
                    && !player.containerMenu.stillValid(player)) player.closeContainer();
            for (var player : level.players()) if (player.containerMenu != player.inventoryMenu
                    && player.containerMenu.slots.stream().anyMatch(slot -> slot.container == existing)) player.closeContainer();
        }
        if (level.getBlockState(source) != state || !level.getBlockState(destination).isAir()) return false;
        var data = existing == null ? null : existing.saveWithFullMetadata(level.registryAccess()).copy();
        var destinationData = data == null ? null : data.copy();
        if (destinationData != null) {
            destinationData.putInt("x", destination.getX()); destinationData.putInt("y", destination.getY());
            destinationData.putInt("z", destination.getZ());
        }
        BlockEntity arriving = data == null ? null : BlockEntity.loadStatic(destination, state, destinationData, level.registryAccess());
        if (data != null && (arriving == null || !arriving.getType().isValid(state))) return false;
        if (arriving != null) arriving.setLevel(level);
        List<ScheduledTick<Block>> ticks = PistonBlockEntities.pendingTicks(level, source);
        boolean natural = OreOrigins.isNatural(level, source, state);
        boolean success = PistonLinks.operation(level, direction, true, () -> {
            PistonLinks.capture(level, List.of(source));
            if (existing != null) level.removeBlockEntity(source);
            boolean committed = false;
            try {
                if (!level.setBlock(source, Blocks.AIR.defaultBlockState(), FLAGS)) return false;
                boolean placed = arriving == null ? level.setBlock(destination, state, FLAGS)
                        : PistonBlockEntities.withRestore(level, destination, arriving,
                            () -> level.setBlock(destination, state, FLAGS));
                committed = placed && level.getBlockState(destination) == state
                        && (!state.hasBlockEntity() || level.getBlockEntity(destination) == arriving);
                return committed;
            } finally {
                if (!committed) {
                    // Neither failed write may consume the only serialized copy of the inventory.
                    if (level.getBlockState(destination) == state) {
                        level.removeBlockEntity(destination);
                        level.setBlock(destination, Blocks.AIR.defaultBlockState(), FLAGS);
                    }
                    var restored = data == null ? null : BlockEntity.loadStatic(source, state, data, level.registryAccess());
                    if (restored == null) level.setBlock(source, state, FLAGS);
                    else {
                        restored.setLevel(level);
                        PistonBlockEntities.withRestore(level, source, restored, () -> level.setBlock(source, state, FLAGS));
                        if (level.getBlockEntity(source) != restored) level.setBlockEntity(restored);
                    }
                    if (level.getBlockState(source) != state || data != null && restored == null)
                        throw new IllegalStateException("Block relocation rollback failed at " + source);
                }
            }
        });
        if (!success) {
            if (natural) OreOrigins.markNatural(level, source);
            return false;
        }
        PistonBlockEntities.clearTicks(level, source);
        for (var tick : ticks) if (tick.type() == state.getBlock()) level.getBlockTicks().schedule(new ScheduledTick<>(
                tick.type(), destination, Math.max(level.getGameTime() + 1, tick.triggerTick()), tick.priority(), tick.subTickOrder()));
        if (natural) OreOrigins.markNatural(level, destination);
        else if (OreOrigins.isOre(state)) OreOrigins.markPlaced(level, destination);
        level.updateNeighborsAt(source, state.getBlock());
        level.updateNeighborsAt(destination, state.getBlock());
        level.updateNeighbourForOutputSignal(source, state.getBlock());
        level.updateNeighbourForOutputSignal(destination, state.getBlock());
        return true;
    }

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && PistonChunkGuard.isLoaded(level, pos);
    }
}
