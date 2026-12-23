package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import dev.govnoshevanie2.mixin.CrafterBlockInvoker;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.function.Predicate;

/** Shared native slot insertion rules for machine output. */
public final class MachineInventory {
    private static final ScopedValue<Boolean> CRAFTER_EJECTION = ScopedValue.newInstance();

    public static void crafterEjection(Runnable spawn) {
        ScopedValue.where(CRAFTER_EJECTION, Boolean.TRUE).run(spawn);
    }

    public static boolean isCrafterEjection() { return CRAFTER_EJECTION.isBound(); }
    private static final int CRAFTER_CRAFTS_PER_TICK = 64;
    private static final class CrafterCraftBudget {
        long tick = Long.MIN_VALUE;
        int crafts;
    }
    private static final AttachmentType<CrafterCraftBudget> CRAFTER_CRAFT_BUDGET =
            AttachmentRegistry.create(Govnoshevanie2.id("conveyor_crafter_craft_budget"));
    private static final AttachmentType<Integer> CRAFTER_LAST_INPUT_FACE = AttachmentRegistry.create(
            Govnoshevanie2.id("conveyor_crafter_last_input_face"), builder -> builder.persistent(Codec.INT));
    /** Machines with distinct ingredient/fuel roles can route automatic input independently of its approach face. */
    public interface Input {
        int machineInputSlot(ItemStack stack);
    }

    private MachineInventory() {}

    /** Register persistent crafter attachments before any saved block entity is decoded. */
    public static void initialize() {}

    /** Inserts a balanced batch of ingredients only where native recipe resolution allows them. */
    static int insertCrafter(CrafterBlockEntity crafter, ItemStack offered, ServerLevel level, Direction inputFace) {
        if (offered.isEmpty() || !(level.getBlockState(crafter.getBlockPos()).getBlock() instanceof CrafterBlock block)) return 0;
        // Automation follows the player's planned recipe layout: unused positions must be disabled,
        // while every enabled position must already contain its ingredient template.
        if (!plannedCrafter(crafter)) return 0;
        var candidates = new java.util.ArrayList<Integer>();
        for (int slot = 0; slot < crafter.getContainerSize(); slot++) {
            ItemStack present = crafter.getItem(slot);
            if (crafter.isSlotDisabled(slot)
                    || !ItemStack.isSameItemSameComponents(present, offered)
                    || present.getCount() >= Math.min(present.getMaxStackSize(), crafter.getMaxStackSize())) continue;
            if (recipeAfterInsertion(crafter, slot, offered, level)) candidates.add(slot);
        }
        // A conveyor may keep presenting items after every compatible slot has
        // reached its stack limit. In that case there is nothing to insert, but
        // a complete native recipe can still be waiting for our next craft batch.
        int inserted = candidates.isEmpty() ? 0 : distributeEvenly(crafter, offered, candidates);
        if (inserted > 0) {
            ((AttachmentTarget) crafter).setAttached(CRAFTER_LAST_INPUT_FACE, inputFace.get3DDataValue());
            crafter.setChanged();
        }

        craftReadyCrafter(crafter, level);
        return inserted;
    }

    /** Resume only crafters that have already received conveyor input. */
    static void resumeCrafter(CrafterBlockEntity crafter, ServerLevel level) {
        // Keep the shipped attachment as the persistent conveyor-automation marker.
        // Its old direction must never override the orientation selected by the player.
        if (((AttachmentTarget) crafter).getAttached(CRAFTER_LAST_INPUT_FACE) != null)
            craftReadyCrafter(crafter, level);
    }

    private static void craftReadyCrafter(CrafterBlockEntity crafter, ServerLevel level) {
        if (!(level.getBlockState(crafter.getBlockPos()).getBlock() instanceof CrafterBlock block)) return;
        if (!plannedCrafter(crafter)) return;
        int craftsAvailable = Integer.MAX_VALUE;
        boolean ready = false;
        for (int slot = 0; slot < crafter.getContainerSize(); slot++) {
            ItemStack ingredient = crafter.getItem(slot);
            if (ingredient.isEmpty() || crafter.isSlotDisabled(slot)) continue;
            ready = true;
            craftsAvailable = Math.min(craftsAvailable, ingredient.getCount() - 1);
        }
        if (!ready || craftsAvailable <= 0) return;

        BlockState state = level.getBlockState(crafter.getBlockPos());
        CrafterBlockInvoker invoker = (CrafterBlockInvoker) (Object) block;
        AttachmentTarget attachment = (AttachmentTarget) crafter;
        long tick = level.getGameTime();
        CrafterCraftBudget budget = attachment.getAttached(CRAFTER_CRAFT_BUDGET);
        if (budget == null) {
            budget = new CrafterCraftBudget();
            attachment.setAttached(CRAFTER_CRAFT_BUDGET, budget);
        }
        if (budget.tick != tick) { budget.tick = tick; budget.crafts = 0; }
        int craftLimit = Math.min(craftsAvailable, Math.max(0, CRAFTER_CRAFTS_PER_TICK - budget.crafts));
        for (int crafted = 0; crafted < craftLimit; crafted++) {
            if (CrafterBlock.getPotentialResults(level, crafter.asCraftInput()).isEmpty()) break;
            invoker.govnoshevanie2$dispenseFrom(state, level, crafter.getBlockPos());
            budget.crafts++;
        }
    }

    private static boolean plannedCrafter(CrafterBlockEntity crafter) {
        for (int slot=0;slot<crafter.getContainerSize();slot++) {
            boolean empty=crafter.getItem(slot).isEmpty();
            if(crafter.isSlotDisabled(slot)?!empty:empty)return false;
        }
        return true;
    }

    /** Water-fills the eligible slots in count order without a per-item insertion loop. */
    private static int distributeEvenly(CrafterBlockEntity crafter, ItemStack offered, java.util.List<Integer> slots) {
        int remaining = Math.min(offered.getCount(), slots.stream().mapToInt(slot -> {
            ItemStack stack = crafter.getItem(slot);
            return Math.max(0, Math.min(stack.getMaxStackSize(), crafter.getMaxStackSize()) - stack.getCount());
        }).sum());
        int requested = remaining;
        int low = slots.stream().mapToInt(slot -> crafter.getItem(slot).getCount()).min().orElse(0);
        int high = crafter.getMaxStackSize();
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (levelCost(crafter, slots, middle) <= remaining) low = middle;
            else high = middle - 1;
        }
        int cost = levelCost(crafter, slots, low);
        for (int slot : slots) {
            ItemStack stack = crafter.getItem(slot);
            int cap = Math.min(stack.getMaxStackSize(), crafter.getMaxStackSize());
            stack.grow(Math.max(0, Math.min(cap, low) - stack.getCount()));
        }
        remaining -= cost;
        // The water level leaves fewer than one unit per unsaturated slot.
        while (remaining > 0) {
            int lowest = Integer.MAX_VALUE;
            for (int slot : slots) {
                ItemStack stack = crafter.getItem(slot);
                if (stack.getCount() < Math.min(stack.getMaxStackSize(), crafter.getMaxStackSize()))
                    lowest = Math.min(lowest, stack.getCount());
            }
            if (lowest == Integer.MAX_VALUE) break;
            for (int slot : slots) {
                ItemStack stack = crafter.getItem(slot);
                if (remaining > 0 && stack.getCount() == lowest
                        && stack.getCount() < Math.min(stack.getMaxStackSize(), crafter.getMaxStackSize())) {
                    stack.grow(1);
                    remaining--;
                }
            }
        }
        int inserted = requested - remaining;
        offered.shrink(inserted);
        return inserted;
    }

    private static int levelCost(CrafterBlockEntity crafter, java.util.List<Integer> slots, int targetLevel) {
        int cost = 0;
        for (int slot : slots) {
            ItemStack stack = crafter.getItem(slot);
            int cap = Math.min(stack.getMaxStackSize(), crafter.getMaxStackSize());
            cost += Math.max(0, Math.min(cap, targetLevel) - stack.getCount());
        }
        return cost;
    }

    private static boolean recipeAfterInsertion(CrafterBlockEntity crafter, int slot, ItemStack offered, ServerLevel level) {
        var candidate = new java.util.ArrayList<ItemStack>(crafter.getItems().size());
        for (ItemStack item : crafter.getItems()) candidate.add(item.copy());
        ItemStack existing = candidate.get(slot);
        if (existing.isEmpty()) candidate.set(slot, offered.copyWithCount(1));
        else existing.grow(1);
        return !CrafterBlock.getPotentialResults(level,
                net.minecraft.world.item.crafting.CraftingInput.of(crafter.getWidth(), crafter.getHeight(), candidate)).isEmpty();
    }

    /** Uses vanilla container lookup without allowing a double chest to load its other half. */
    static Container containerAt(ServerLevel level, BlockPos pos) {
        return loadedContainerPosition(level, pos) ? HopperBlockEntity.getContainerAt(level, pos) : null;
    }

    /** Recheck the live block before insertion, including cached ports whose block was replaced. */
    static Container copperChestAt(ServerLevel level,BlockPos pos) {
        if(!loadedContainerPosition(level,pos))return null;
        var state=level.getBlockState(pos);
        if(!(state.getBlock() instanceof net.minecraft.world.level.block.CopperChestBlock chest)
                ||!state.is(net.minecraft.tags.BlockTags.COPPER_CHESTS))return null;
        if(!(level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity entity)
                ||!entity.getType().isValid(state))return null;
        // Native hopper lookup can fall back to a passing container entity if its
        // block-container lookup fails. Machine output must address the chest itself.
        return ChestBlock.getContainer(chest,state,level,pos,true);
    }

    /** Insert machine output into a loaded container in front, dropping any remainder at that face. */
    static void outputFromFace(ServerLevel level, BlockPos pos, Direction face, ItemStack stack) {
        outputFromFace(level,pos,face,stack,false);
    }

    static void outputFromFace(ServerLevel level, BlockPos pos, Direction face, ItemStack stack, boolean copperChestsOnly) {
        if (stack.isEmpty()) return;
        Container destination=copperChestsOnly?copperChestAt(level,pos.relative(face)):containerAt(level,pos.relative(face));
        if(destination!=null&&destination!=level.getBlockEntity(pos))
            insert(destination,stack,face.getOpposite());
        if(!stack.isEmpty())Block.popResourceFromFace(level,pos,face,stack);
    }

    /** Stable key for per-container state, including both halves of a double chest. */
    static ContainerKey containerKeyAt(ServerLevel level, BlockPos pos) {
        if (!loadedContainerPosition(level, pos)) return null;
        var state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos mate = ChestBlock.getConnectedBlockPos(pos, state);
            long first = pos.asLong();
            long second = mate.asLong();
            return first <= second ? new ContainerKey(first, second) : new ContainerKey(second, first);
        }
        long packed = pos.asLong();
        return new ContainerKey(packed, packed);
    }

    record ContainerKey(long first, long second) { }

    public static boolean loadedContainerPosition(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        var state = level.getBlockState(pos);
        return !(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                || level.hasChunkAt(ChestBlock.getConnectedBlockPos(pos, state));
    }

    /** Selects an accessible source slot; an empty template accepts any item. */
    static int extractionSlot(Container source, Container destination, Direction face, ItemStack template) {
        return extractionSlot(source, destination, face,
                stack -> template.isEmpty() || ItemStack.isSameItemSameComponents(stack, template));
    }

    /** Selects an accessible source slot using a caller-specific filter. */
    static int extractionSlot(Container source, Container destination, Direction face, Predicate<ItemStack> accepts) {
        // Furnace faces expose input/fuel to hoppers too. An unloading frame is an
        // output port, so select only the native result slot independent of its face.
        int outputSlot = source instanceof AbstractFurnaceBlockEntity ? 2
                : source instanceof BrewingStandBlockEntity ? -2 : -1;
        if (outputSlot >= 0) {
            return outputSlot < source.getContainerSize()
                    && canExtract(source, destination, null, outputSlot, face, accepts) ? outputSlot : -1;
        }
        if (outputSlot == -2) {
            for (int slot = 0; slot < Math.min(3, source.getContainerSize()); slot++)
                if (canExtract(source, destination, null, slot, face, accepts)) return slot;
            return -1;
        }
        WorldlyContainer sided = source instanceof WorldlyContainer worldly ? worldly : null;
        int[] slots = sided == null ? null : sided.getSlotsForFace(face);
        int size = slots == null ? source.getContainerSize() : slots.length;
        for (int i = 0; i < size; i++) {
            int slot = slots == null ? i : slots[i];
            if (slot < 0 || slot >= source.getContainerSize()) continue;
            if (canExtract(source, destination, sided, slot, face, accepts)) return slot;
        }
        return -1;
    }

    /** Checks whether one exact source slot is extractable through a frame's output face. */
    static boolean canExtractSlot(Container source, Container destination, int slot, Direction face,
                                  Predicate<ItemStack> accepts) {
        if (slot < 0 || slot >= source.getContainerSize()) return false;
        if (source instanceof AbstractFurnaceBlockEntity)
            return slot == 2 && canExtract(source, destination, null, slot, face, accepts);
        if (source instanceof BrewingStandBlockEntity)
            return slot < Math.min(3, source.getContainerSize())
                    && canExtract(source, destination, null, slot, face, accepts);
        WorldlyContainer sided = source instanceof WorldlyContainer worldly ? worldly : null;
        if (sided != null) {
            int[] slots = sided.getSlotsForFace(face);
            if (slots != null) {
                boolean exposed = false;
                for (int candidate : slots) if (candidate == slot) { exposed = true; break; }
                if (!exposed) return false;
            }
        }
        return canExtract(source, destination, sided, slot, face, accepts);
    }

    private static boolean canExtract(Container source, Container destination, WorldlyContainer sided,
                                      int slot, Direction face, ItemStack template) {
        return canExtract(source, destination, sided, slot, face,
                stack -> template.isEmpty() || ItemStack.isSameItemSameComponents(stack, template));
    }

    private static boolean canExtract(Container source, Container destination, WorldlyContainer sided,
                                      int slot, Direction face, Predicate<ItemStack> accepts) {
        ItemStack stack = source.getItem(slot);
        return !stack.isEmpty() && accepts.test(stack)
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
