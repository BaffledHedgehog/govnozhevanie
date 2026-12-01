package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/** Ephemeral damage belongs to the block's chunk, shared by all mining cores. */
public final class MiningDamage {
    private static final AttachmentType<Long2ObjectOpenHashMap<Progress>> DAMAGE =
            AttachmentRegistry.create(Govnoshevanie2.id("mining_damage"));
    private static final ItemStack[] TOOLS = {new ItemStack(Items.DIAMOND_PICKAXE),
            new ItemStack(Items.DIAMOND_AXE), new ItemStack(Items.DIAMOND_SHOVEL),
            new ItemStack(Items.DIAMOND_HOE), new ItemStack(Items.DIAMOND_SWORD)};

    private MiningDamage() {}

    static ItemStack diamondTool(BlockState state) {
        ItemStack best = TOOLS[0];
        for (ItemStack candidate : TOOLS)
            if (candidate.getDestroySpeed(state) > best.getDestroySpeed(state)) best = candidate;
        return best;
    }

    static Progress get(LevelChunk chunk, BlockPos pos, BlockState state) {
        var map = ((AttachmentTarget)chunk).getAttachedOrCreate(DAMAGE, Long2ObjectOpenHashMap::new);
        return map.computeIfAbsent(pos.asLong(), ignored -> new Progress(state));
    }

    public static void changed(LevelChunk chunk, BlockPos pos, BlockState before, BlockState after) {
        if (before == null || before == after || !(chunk.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return;
        var map = ((AttachmentTarget)chunk).getAttached(DAMAGE);
        if (map == null) return;
        var old = map.remove(pos.asLong());
        if (old != null && old.stage >= 0) level.destroyBlockProgress(old.id, pos, -1);
    }

    static final class Progress {
        final ItemStack tool;
        final int id = DrillCracks.allocateBreakerId();
        float damage;
        int stage = -1;
        long lastVisual = Long.MIN_VALUE;

        Progress(BlockState state) {
            tool = diamondTool(state);
        }

        boolean hit(ServerLevel level, BlockPos pos, BlockState state) {
            float hardness = state.getDestroySpeed(level, pos);
            if (hardness < 0) return false;
            damage = hardness == 0 ? 1 : Math.min(1, damage + tool.getDestroySpeed(state)
                    / hardness / (!state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state) ? 30 : 100)
                    * fluidSpeed(level, pos));
            int next = Math.min(9, (int)(damage * 10));
            long now = level.getGameTime();
            // Native client expires stale crack entries after 400 ticks.
            if ((next != stage || now - lastVisual >= 200) && MachineWorkBudget.claimVisual(level)) {
                level.destroyBlockProgress(id, pos, next);
                stage = next;
                lastVisual = now;
            }
            return damage >= 1;
        }
    }

    /** The two cells immediately above the target correspond to a submerged unenchanted miner. */
    static float fluidSpeed(ServerLevel level, BlockPos pos) {
        return miningFluid(level.getFluidState(pos.above())) && miningFluid(level.getFluidState(pos.above(2))) ? 0.2F : 1F;
    }

    private static boolean miningFluid(net.minecraft.world.level.material.FluidState fluid) {
        return fluid.is(net.minecraft.tags.FluidTags.WATER) || fluid.is(net.minecraft.tags.FluidTags.LAVA);
    }
}
