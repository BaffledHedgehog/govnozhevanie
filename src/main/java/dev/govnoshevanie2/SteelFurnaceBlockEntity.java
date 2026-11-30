package dev.govnoshevanie2;

import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.Vec3;

/** Continuous paid-world-time processing. An unpaid tick cancels progress without consuming inputs. */
public final class SteelFurnaceBlockEntity extends BaseContainerBlockEntity implements WorldlyContainer, MachineInventory.Input {
    public static final int ENERGY = 200, DURATION = 200;
    static final int SOUND_PERIOD = 112;
    private NonNullList<ItemStack> items = NonNullList.withSize(2, ItemStack.EMPTY);
    private long started = -1, lastPaid = -1;
    private static final int[] INPUTS = {0, 1};
    public SteelFurnaceBlockEntity(BlockPos pos, BlockState state) { super(Content.STEEL_FURNACE_ENTITY, pos, state); }
    @Override protected Component getDefaultName() { return Component.translatable("block.govnoshevanie2.steel_furnace"); }
    @Override protected NonNullList<ItemStack> getItems() { return items; }
    @Override protected void setItems(NonNullList<ItemStack> items) { this.items = items; }
    @Override public int getContainerSize() { return 2; }
    @Override public int getMaxStackSize() { return 64; }
    @Override public int[] getSlotsForFace(Direction face) { return INPUTS; }
    @Override public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction face) { return canPlaceItem(slot, stack); }
    @Override public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction face) { return false; }
    @Override public boolean canPlaceItem(int slot, ItemStack stack) { return slot == machineInputSlot(stack); }
    @Override public int machineInputSlot(ItemStack stack) { return stack.is(ItemTags.COALS) ? 0 : stack.is(Items.IRON_INGOT) ? 1 : -1; }
    private boolean ready() { return items.get(0).is(ItemTags.COALS) && items.get(0).getCount() >= 2 && items.get(1).is(Items.IRON_INGOT); }
    public int progress() { return started < 0 || lastPaid < started ? 0 : (int)Math.min(DURATION, ProcessingClock.due(lastPaid, started, 1) + 1); }
    public boolean work(ServerLevel world) {
        if (!ready()) { stop();return false; }
        long now = world.getGameTime();
        if (lastPaid == now) return false;
        if (lastPaid < 0 || now < lastPaid || ProcessingClock.elapsed(now, lastPaid) > 0 || started < 0) started = now;
        lastPaid = now;setLit(true);
        WorkSoundLoop.touch(world, worldPosition, Content.STEEL_FURNACE_SOUND, SOUND_PERIOD, .8f);
        // Save clocks without sending comparator updates on every paid tick.
        var chunk = world.getChunkSource().getChunkNow(worldPosition.getX() >> 4, worldPosition.getZ() >> 4);
        if (chunk != null) chunk.markUnsaved();
        if (progress() >= DURATION && emit(world)) {
            started = -1;
            if (!ready()) setLit(false);
            setChanged();
        }
        return true;
    }
    private boolean emit(ServerLevel world) {
        Direction face = getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        var point = Vec3.atCenterOf(worldPosition).relative(face, .76).add(0, -.15, 0);
        if (!world.hasChunkAt(BlockPos.containing(point))) return false;
        var drop = new ItemEntity(world, point.x, point.y, point.z, new ItemStack(Content.STEEL_INGOT));
        if (!world.noCollision(drop, drop.getBoundingBox())) return false;
        drop.setDefaultPickUpDelay();drop.setDeltaMovement(face.getStepX() * .12, .04, face.getStepZ() * .12);
        var coal = items.get(0).copy();var iron = items.get(1).copy();
        if (!world.addFreshEntity(drop)) return false;
        if (!ItemStack.matches(coal, items.get(0)) || !ItemStack.matches(iron, items.get(1)) || !ready()) { drop.discard();return false; }
        items.get(0).shrink(2);items.get(1).shrink(1);return true;
    }
    public void checkPowerGap() { if (level != null && started >= 0 && ProcessingClock.elapsed(level.getGameTime(), lastPaid) > 0) stop(); }
    private void stop() { if (started >= 0 || lastPaid >= 0) { started = lastPaid = -1;setChanged(); }setLit(false); }
    private void setLit(boolean lit) {
        if (level == null || isRemoved() || getBlockState().getValue(BlockStateProperties.LIT) == lit) return;
        level.setBlock(worldPosition, getBlockState().setValue(BlockStateProperties.LIT, lit), Block.UPDATE_CLIENTS);
    }
    @Override protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);items = NonNullList.withSize(2, ItemStack.EMPTY);ContainerHelper.loadAllItems(input, items);
        started = input.getLongOr("steel_started", -1);lastPaid = input.getLongOr("steel_paid", -1);
    }
    @Override protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);ContainerHelper.saveAllItems(output, items);
        output.putLong("steel_started", started);output.putLong("steel_paid", lastPaid);
    }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel world) { Containers.dropContents(world, pos, this);clearContent(); }
        super.preRemoveSideEffects(pos, state);
    }
    @Override protected AbstractContainerMenu createMenu(int id, Inventory inventory) { return new InputMenu(id, inventory, this); }
    private static final class InputMenu extends AbstractContainerMenu {
        private final SteelFurnaceBlockEntity furnace;
        InputMenu(int id, Inventory inventory, SteelFurnaceBlockEntity furnace) {
            super(MenuType.GENERIC_9x1, id);this.furnace = furnace;
            for (int i = 0; i < 2; i++) {
                final int input = i;
                addSlot(new Slot(furnace, i, 8 + i * 18, 18) {
                    @Override public boolean mayPlace(ItemStack stack) { return furnace.canPlaceItem(input, stack); }
                });
            }
            var unused = new SimpleContainer(7);
            for (int i = 0; i < 7; i++) addSlot(new Slot(unused, i, 44 + i * 18, 18) {
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public boolean mayPickup(Player player) { return false; }
            });
            addStandardInventorySlots(inventory, 8, 50);
        }
        @Override public boolean stillValid(Player player) { return furnace.stillValid(player); }
        @Override public ItemStack quickMoveStack(Player player, int index) {
            if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
            var slot = slots.get(index);var stack = slot.getItem();if (stack.isEmpty()) return ItemStack.EMPTY;
            var before = stack.copy();
            if (index < 9) { if (!moveItemStackTo(stack, 9, slots.size(), true)) return ItemStack.EMPTY; }
            else { int target = furnace.machineInputSlot(stack);if (target < 0 || !moveItemStackTo(stack, target, target + 1, false)) return ItemStack.EMPTY; }
            if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);else slot.setChanged();return before;
        }
    }
}
