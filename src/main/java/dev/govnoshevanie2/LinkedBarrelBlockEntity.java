package dev.govnoshevanie2;

import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.*;
import java.util.UUID;

/** A physical endpoint. Contents have exactly one owner in LinkedBarrels.Data. */
public final class LinkedBarrelBlockEntity extends BaseContainerBlockEntity {
    UUID endpoint = UUID.randomUUID();
    private boolean released;
    private final NonNullList<ItemStack> detached = NonNullList.withSize(27, ItemStack.EMPTY);
    private final ContainerOpenersCounter openers = new ContainerOpenersCounter() {
        protected void onOpen(Level world, BlockPos pos, BlockState state) { sound(true); setOpen(true); }
        protected void onClose(Level world, BlockPos pos, BlockState state) { sound(false); setOpen(false); }
        protected void openerCountChanged(Level world, BlockPos pos, BlockState state, int oldCount, int count) {}
        public boolean isOwnContainer(Player player) {
            return player.containerMenu instanceof ChestMenu menu && menu.getContainer() == LinkedBarrelBlockEntity.this;
        }
    };
    public LinkedBarrelBlockEntity(BlockPos pos, BlockState state) { super(Content.LINKED_BARREL_ENTITY, pos, state); }
    @Override public int getContainerSize() { return 27; }
    @Override protected Component getDefaultName() { return Component.translatable("block.govnoshevanie2.linked_barrel"); }
    @Override protected NonNullList<ItemStack> getItems() {
        return level instanceof ServerLevel world && !isRemoved() && !released ? LinkedBarrels.items(world, this) : detached;
    }
    @Override protected void setItems(NonNullList<ItemStack> items) {
        var target = getItems();
        for (int i = 0; i < 27; i++) target.set(i, i < items.size() ? items.get(i) : ItemStack.EMPTY);
        setChanged();
    }
    @Override public void setChanged() {
        super.setChanged();
        if (level instanceof ServerLevel world && !isRemoved() && !released) LinkedBarrels.changed(world, this);
    }
    @Override protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        endpoint = input.read("endpoint", net.minecraft.core.UUIDUtil.CODEC).orElseGet(UUID::randomUUID);
    }
    @Override protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.store("endpoint", net.minecraft.core.UUIDUtil.CODEC, endpoint);
        // Never serialize the shared contents into both endpoints/piston cargos.
    }
    @Override protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
        return ChestMenu.threeRows(id, inventory, this);
    }
    @Override public boolean stillValid(Player player) {
        return !released && !isRemoved() && level != null && level.getBlockEntity(worldPosition) == this && super.stillValid(player);
    }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (released) return;
        released = true;
        if (level instanceof ServerLevel world) LinkedBarrels.remove(world, this);
        super.preRemoveSideEffects(pos, state);
    }
    @Override public void startOpen(ContainerUser user) {
        if (!released && !isRemoved() && !user.getLivingEntity().isSpectator())
            openers.incrementOpeners(user.getLivingEntity(), level, worldPosition, getBlockState(), user.getContainerInteractionRange());
    }
    @Override public void stopOpen(ContainerUser user) {
        if (!released && !isRemoved() && !user.getLivingEntity().isSpectator())
            openers.decrementOpeners(user.getLivingEntity(), level, worldPosition, getBlockState());
    }
    @Override public java.util.List<ContainerUser> getEntitiesWithContainerOpen() {
        return openers.getEntitiesWithContainerOpen(level, worldPosition);
    }
    void recheckOpen() { if (!isRemoved()) openers.recheckOpeners(level, worldPosition, getBlockState()); }
    private void setOpen(boolean value) {
        if (!released && level != null && !isRemoved() && level.getBlockEntity(worldPosition) == this
                && level.getBlockState(worldPosition).is(Content.LINKED_BARREL)
                && getBlockState().getValue(BarrelBlock.OPEN) != value)
            level.setBlock(worldPosition, getBlockState().setValue(BarrelBlock.OPEN, value), 2);
    }
    private void sound(boolean opening) {
        if (level == null) return;
        level.playSound(null, worldPosition, opening ? SoundEvents.BARREL_OPEN : SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, .5f, 1);
        level.playSound(null, worldPosition, opening ? SoundEvents.ENDER_CHEST_OPEN : SoundEvents.ENDER_CHEST_CLOSE, SoundSource.BLOCKS, .35f, 1);
    }
}
