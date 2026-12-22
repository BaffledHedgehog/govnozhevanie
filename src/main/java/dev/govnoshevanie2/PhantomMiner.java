package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Mines loot from the deterministic untouched terrain sample without editing either world. */
final class PhantomMiner {
    private static final int CELLS_PER_LAYER = 49;
    private static final int MAX_SCAN_WORK_PER_WAKE = 64;

    private PhantomMiner() {}

    static BlockPos targetAt(ServerLevel level, BlockPos core, int cursor) {
        int withinLayer = cursor % CELLS_PER_LAYER;
        int dx = withinLayer % 7 - 3;
        int dz = withinLayer / 7 - 3;
        return new BlockPos(core.getX() + dx, level.getMaxY() - cursor / CELLS_PER_LAYER, core.getZ() + dz);
    }

    static boolean work(ServerLevel level, BlockPos core, MechanismMiner.State state,
                        List<MechanismMiner.Port> containers) {
        long gameTick = level.getGameTime();
        if (state.lastGameTick() == gameTick) return false;

        int layers = level.getHeight();
        int totalPositions = layers * CELLS_PER_LAYER;
        if (totalPositions == 0) {
            state.resetPhantomCursor();
            return false;
        }
        if (state.cursor() < 0 || state.cursor() >= totalPositions) state.resetPhantomCursor();

        List<MechanismMiner.Port> orderedContainers = state.orderedContainers(level, core, containers);
        BlockPos.MutableBlockPos target = new BlockPos.MutableBlockPos();
        for (int inspected = 0; inspected < MAX_SCAN_WORK_PER_WAKE; inspected++) {
            if (MachineWorkBudget.claim(level, 1) == 0) return false;
            int cursor = state.cursor();
            target.set(targetAt(level, core, cursor));
            if (level.isOutsideBuildHeight(target) || !level.getWorldBorder().isWithinBounds(target)) {
                state.advancePhantom(totalPositions);
                continue;
            }

            PhantomTerrainSampler.BlockSample sample = PhantomTerrainSampler.get(level, target);
            if (sample == null) return false;
            BlockState block = sample.state();
            if (skip(block, sample.level(), target)) {
                state.advancePhantom(totalPositions);
                continue;
            }

            float hardness = block.getDestroySpeed(sample.level(), target);
            if (hardness < 0) {
                state.advancePhantom(totalPositions);
                continue;
            }
            if (MachineWorkBudget.claim(level, 8) < 8) return false;
            long packed = target.asLong();
            ItemStack tool = MiningDamage.diamondTool(block);
            float damage = state.phantomTarget() == packed ? state.phantomDamage() : 0;
            damage = hardness == 0 ? 1 : Math.min(1, damage + tool.getDestroySpeed(block) / hardness
                    / (!block.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(block) ? 30 : 100)
                    * MiningDamage.fluidSpeed(sample.level(), target));
            state.phantomProgress(packed, damage);
            state.lastGameTick(gameTick);
            state.phantomBeam(level, core, target, gameTick);
            if (damage >= 1) {
                emitLoot(level, core, target, sample, tool, orderedContainers);
                state.advancePhantom(totalPositions);
            }
            return true;
        }
        return false;
    }

    private static boolean skip(BlockState state, ServerLevel level, BlockPos pos) {
        return state.isAir() || state.getBlock() instanceof LiquidBlock || state.is(Blocks.BUBBLE_COLUMN)
                || state.is(Blocks.BEDROCK) || state.getDestroySpeed(level, pos) < 0;
    }

    private static void emitLoot(ServerLevel level, BlockPos core, BlockPos target,
                                 PhantomTerrainSampler.BlockSample sample, ItemStack tool,
                                 List<MechanismMiner.Port> containers) {
        Vec3 output = new Vec3(core.getX() + .5, core.getY() - .25, core.getZ() + .5);
        try (MiningDrops.Scope ignored = MiningDrops.openExternal(sample.level(), output, drop -> {
            MechanismMiner.insertIntoNearest(level, containers, drop, target, true);
            if (!drop.isEmpty()) {
                var entity = new ItemEntity(level, output.x, output.y, output.z, drop.copy());
                entity.setDefaultPickUpDelay();
                level.addFreshEntity(entity);
                drop.setCount(0);
            }
            return true;
        }, orb -> {
            var transferred = new net.minecraft.world.entity.ExperienceOrb(level, output, Vec3.ZERO, orb.getValue());
            level.addFreshEntity(transferred);
        })) {
            Block.dropResources(sample.state(), sample.level(), target, sample.blockEntity(), null, tool);
        }
    }
}
