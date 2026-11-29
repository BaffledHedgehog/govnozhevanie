package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

/** Shared native slot insertion rules for machine output. */
final class MachineInventory {
    private MachineInventory() {}

    /** Uses vanilla container lookup without allowing a double chest to load its other half. */
    static Container containerAt(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return null;
        var state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                && !level.hasChunkAt(ChestBlock.getConnectedBlockPos(pos, state))) return null;
        return HopperBlockEntity.getContainerAt(level, pos);
    }

    /** Inserts as much as possible and returns the moved item count. */
    static int insert(Container container, ItemStack stack, Direction face) {
        if (stack.isEmpty()) return 0;
        int inserted = 0;
        WorldlyContainer sided = container instanceof WorldlyContainer worldly && face != null ? worldly : null;
        int[] exposedSlots = sided == null ? null : sided.getSlotsForFace(face);
        int slotCount = exposedSlots == null ? container.getContainerSize() : exposedSlots.length;
        for (int i = 0; i < slotCount; i++) {
            int slot = exposedSlots == null ? i : exposedSlots[i];
            if (slot < 0 || slot >= container.getContainerSize() || !container.canPlaceItem(slot, stack)) continue;
            if (sided != null && !sided.canPlaceItemThroughFace(slot, stack, face)) continue;
            ItemStack existing = container.getItem(slot);
            if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, stack)) continue;
            int maximum = Math.min(container.getMaxStackSize(), stack.getMaxStackSize());
            int moved = Math.min(stack.getCount(), maximum - existing.getCount());
            if (moved <= 0) continue;
            if (existing.isEmpty()) container.setItem(slot, stack.copyWithCount(moved));
            else existing.grow(moved);
            stack.shrink(moved);
            inserted += moved;
            if (stack.isEmpty()) break;
        }
        if (inserted > 0) container.setChanged();
        return inserted;
    }
}
