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
public final class MachineInventory {
    /** Machines with distinct ingredient/fuel roles can route automatic input independently of its approach face. */
    public interface Input {
        int machineInputSlot(ItemStack stack);
    }

    private MachineInventory() {}

    /** Uses vanilla container lookup without allowing a double chest to load its other half. */
    static Container containerAt(ServerLevel level, BlockPos pos) {
        return loadedContainerPosition(level, pos) ? HopperBlockEntity.getContainerAt(level, pos) : null;
    }

    public static boolean loadedContainerPosition(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        var state = level.getBlockState(pos);
        return !(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                || level.hasChunkAt(ChestBlock.getConnectedBlockPos(pos, state));
    }

    /** Selects an accessible source slot; an empty template accepts any item. */
    static int extractionSlot(Container source, Container destination, Direction face, ItemStack template) {
        WorldlyContainer sided = source instanceof WorldlyContainer worldly ? worldly : null;
        int[] slots = sided == null ? null : sided.getSlotsForFace(face);
        int size = slots == null ? source.getContainerSize() : slots.length;
        for (int i = 0; i < size; i++) {
            int slot = slots == null ? i : slots[i];
            if (slot < 0 || slot >= source.getContainerSize()) continue;
            if (canExtract(source, destination, sided, slot, face, template)) return slot;
        }
        return -1;
    }

    private static boolean canExtract(Container source, Container destination, WorldlyContainer sided,
                                      int slot, Direction face, ItemStack template) {
        ItemStack stack = source.getItem(slot);
        return !stack.isEmpty() && (template.isEmpty() || ItemStack.isSameItemSameComponents(stack, template))
                && source.canTakeItem(destination, slot, stack)
                && (sided == null || sided.canTakeItemThroughFace(slot, stack, face));
    }

    /** Native insertion owns merging, slot limits and receiving hopper cooldowns. */
    public static int transferStack(Container source, Container destination, Direction outFace, Direction inFace) {
        if (source == destination) return 0;
        WorldlyContainer sided = source instanceof WorldlyContainer worldly && outFace != null ? worldly : null;
        int[] slots = sided == null ? null : sided.getSlotsForFace(outFace);
        int size = slots == null ? source.getContainerSize() : slots.length;
        for (int i = 0; i < size; i++) {
            int slot = slots == null ? i : slots[i];
            if (slot < 0 || slot >= source.getContainerSize()
                    || !canExtract(source, destination, sided, slot, outFace, ItemStack.EMPTY)) continue;
            ItemStack stack = source.getItem(slot);
            int amount = Math.min(stack.getCount(), stack.getMaxStackSize());
            ItemStack remainder = HopperBlockEntity.addItem(source, destination, stack.copyWithCount(amount), inFace);
            int moved = amount - remainder.getCount();
            if (moved == 0) continue;
            source.removeItem(slot, moved);
            source.setChanged();
            return moved;
        }
        return 0;
    }

    /** Inserts as much as possible and returns the moved item count. */
    static int insert(Container container, ItemStack stack, Direction face) {
        if (stack.isEmpty()) return 0;
        Input routing = container instanceof Input input ? input : null;
        int selected = routing == null ? -1 : routing.machineInputSlot(stack);
        if (routing != null && (selected < 0 || selected >= container.getContainerSize())) return 0;
        int inserted = 0;
        WorldlyContainer sided = routing == null && container instanceof WorldlyContainer worldly && face != null ? worldly : null;
        int[] exposedSlots = sided == null ? null : sided.getSlotsForFace(face);
        int slotCount = routing != null ? 1 : exposedSlots == null ? container.getContainerSize() : exposedSlots.length;
        for (int i = 0; i < slotCount; i++) {
            int slot = routing != null ? selected : exposedSlots == null ? i : exposedSlots[i];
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
