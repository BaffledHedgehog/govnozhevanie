package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.UUID;

/** A native chest menu that pages through sparse, persistent map storage. */
public final class CartographerBagMenu extends AbstractContainerMenu {
    private static final int MAP_SLOTS = 45;
    private static final int NAV_FIRST = MAP_SLOTS;
    private static final int NAV_LAST = MAP_SLOTS + 9;
    private static final int PLAYER_FIRST = NAV_LAST;
    private static final int PLAYER_LAST = PLAYER_FIRST + 36;
    private static final int PREVIOUS_SLOT = 45;
    private static final int CLONE_SLOT = 47;
    private static final int PAGE_SLOT = 49;
    private static final int NEXT_SLOT = 53;
    private static final long MAX_PAGE = (Long.MAX_VALUE - (MAP_SLOTS - 1L)) / MAP_SLOTS;

    private final ServerPlayer owner;
    private final int bagInventorySlot;
    private final int bagMenuSlot;
    private final UUID bagId;
    private final CartographerBags.Storage storage;
    private final StorageContainer mapContainer;
    private final NavigationContainer navigation;
    private long page;
    private boolean released;

    CartographerBagMenu(int containerId, ServerPlayer player, ItemStack bag, int bagInventorySlot,
                        UUID bagId, CartographerBags.Storage storage) {
        super(MenuType.GENERIC_9x6, containerId);
        if (CartographerBags.id(bag).filter(bagId::equals).isEmpty()) {
            throw new IllegalArgumentException("Bag stack does not match the menu ID");
        }
        this.owner = player;
        this.bagInventorySlot = bagInventorySlot;
        this.bagMenuSlot = menuSlotForInventoryIndex(bagInventorySlot);
        this.bagId = bagId;
        this.storage = storage;
        this.mapContainer = new StorageContainer();
        this.navigation = new NavigationContainer();

        for (int row = 0; row < 5; row++) {
            for (int column = 0; column < 9; column++) {
                int slot = row * 9 + column;
                addSlot(new MapSlot(slot, 8 + column * 18, 18 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new NavigationSlot(column, 8 + column * 18, 108));
        }
        addStandardInventorySlots(player.getInventory(), 8, 139);
    }

    private static int menuSlotForInventoryIndex(int inventoryIndex) {
        if (inventoryIndex >= 9 && inventoryIndex <= 35) return PLAYER_FIRST + inventoryIndex - 9;
        if (inventoryIndex >= 0 && inventoryIndex <= 8) return PLAYER_FIRST + 27 + inventoryIndex;
        return -1;
    }

    private ItemStack bagAtOriginalSlot() {
        if (bagInventorySlot == Inventory.SLOT_OFFHAND) return owner.getOffhandItem();
        if (bagInventorySlot < 0 || bagInventorySlot >= owner.getInventory().getContainerSize()) {
            return ItemStack.EMPTY;
        }
        return owner.getInventory().getItem(bagInventorySlot);
    }

    private boolean isOriginalBag(ItemStack stack) {
        return CartographerBags.id(stack).filter(bagId::equals).isPresent();
    }

    private long pageStart() {
        return page * MAP_SLOTS;
    }

    private void navigate(int slot) {
        resetQuickCraft();
        if (slot == PREVIOUS_SLOT && page > 0) page--;
        else if (slot == NEXT_SLOT && page < MAX_PAGE) page++;
        navigation.refreshPageLabel();
        broadcastFullState();
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput click, Player player) {
        if (slotId >= NAV_FIRST && slotId < NAV_LAST) {
            if (player == owner && click == ContainerInput.PICKUP && (button == 0 || button == 1)
                    && (slotId == PREVIOUS_SLOT || slotId == NEXT_SLOT)) {
                navigate(slotId);
            } else if (player == owner && click == ContainerInput.PICKUP
                    && (button == 0 || button == 1) && slotId == CLONE_SLOT
                    && player.containerMenu == this && stillValid(player)) {
                int cloned = storage.cloneAllMaps(owner, CartographerBags.scale(bagAtOriginalSlot()));
                if (cloned == 0) owner.sendSystemMessage(Component.translatable(
                        "text.govnoshevanie2.cartographer_bag.clone_empty"), true);
                else if (cloned < 0) owner.sendSystemMessage(Component.translatable(
                        cloned == -1 ? "text.govnoshevanie2.cartographer_bag.clone_insufficient"
                                : "text.govnoshevanie2.cartographer_bag.clone_full"), true);
                else owner.sendSystemMessage(Component.translatable(
                        "text.govnoshevanie2.cartographer_bag.clone_success", cloned), true);
                broadcastFullState();
            } else {
                broadcastFullState();
            }
            return;
        }

        if ((bagMenuSlot >= 0 && slotId == bagMenuSlot)
                || (click == ContainerInput.SWAP && swapTargetsBag(button))) {
            broadcastFullState();
            return;
        }
        super.clicked(slotId, button, click, player);
    }

    private boolean swapTargetsBag(int button) {
        return (bagInventorySlot >= 0 && bagInventorySlot <= 8 && button == bagInventorySlot)
                || (bagInventorySlot == Inventory.SLOT_OFFHAND && button == Inventory.SLOT_OFFHAND);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slotIndex) {
        if (slotIndex < 0 || slotIndex >= slots.size() || slotIndex == bagMenuSlot
                || (slotIndex >= NAV_FIRST && slotIndex < NAV_LAST)) {
            broadcastFullState();
            return ItemStack.EMPTY;
        }

        Slot source = slots.get(slotIndex);
        if (!source.hasItem() || !source.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack = source.getItem();
        ItemStack before = stack.copy();
        boolean moved;
        if (slotIndex < MAP_SLOTS) {
            moved = moveItemStackTo(stack, PLAYER_FIRST, PLAYER_LAST, true);
        } else {
            if (stack.isEmpty() || !CartographerBags.canStore((ServerLevel) player.level(), stack)) {
                return ItemStack.EMPTY;
            }
            moved = moveItemStackTo(stack, 0, MAP_SLOTS, false);
        }
        if (!moved) return ItemStack.EMPTY;

        if (stack.isEmpty()) source.setByPlayer(ItemStack.EMPTY);
        else source.setChanged();
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        source.onTake(player, stack);
        return before;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        int index = slots.indexOf(slot);
        if (index == bagMenuSlot || (index >= NAV_FIRST && index < NAV_LAST)) return false;
        return super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public boolean canDragTo(Slot slot) {
        int index = slots.indexOf(slot);
        return index != bagMenuSlot && !(index >= NAV_FIRST && index < NAV_LAST) && super.canDragTo(slot);
    }

    @Override
    public boolean stillValid(Player player) {
        return !released && player == owner && player.isAlive() && !player.isRemoved() && isOriginalBag(bagAtOriginalSlot());
    }

    @Override
    public void removed(Player player) {
        try {
            super.removed(player);
        } finally {
            if (!released) {
                released = true;
                CartographerBags.release(bagId, this);
            }
        }
    }

    private final class MapSlot extends Slot {
        MapSlot(int logicalSlot, int x, int y) {
            super(mapContainer, logicalSlot, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return !stack.isEmpty() && CartographerBags.canStore((ServerLevel) owner.level(), stack);
        }
    }

    private final class NavigationSlot extends Slot {
        NavigationSlot(int index, int x, int y) {
            super(navigation, index, x, y);
        }

        @Override public boolean mayPlace(ItemStack stack) { return false; }
        @Override public boolean mayPickup(Player player) { return false; }
    }

    private final class StorageContainer implements Container {
        @Override public int getContainerSize() { return MAP_SLOTS; }

        @Override
        public Iterator<ItemStack> iterator() {
            return new Iterator<>() {
                private int slot;
                @Override public boolean hasNext() { return slot < MAP_SLOTS; }
                @Override public ItemStack next() {
                    if (!hasNext()) throw new NoSuchElementException();
                    return getItem(slot++);
                }
            };
        }

        @Override
        public boolean isEmpty() {
            for (int slot = 0; slot < MAP_SLOTS; slot++) if (!getItem(slot).isEmpty()) return false;
            return true;
        }

        @Override
        public ItemStack getItem(int slot) {
            return slot < 0 || slot >= MAP_SLOTS ? ItemStack.EMPTY : storage.get(pageStart() + slot);
        }

        @Override
        public ItemStack removeItem(int slot, int count) {
            if (slot < 0 || slot >= MAP_SLOTS || count <= 0) return ItemStack.EMPTY;
            ItemStack removed = storage.remove(pageStart() + slot, count);
            return removed;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            if (slot < 0 || slot >= MAP_SLOTS) return ItemStack.EMPTY;
            ItemStack removed = storage.take(pageStart() + slot);
            return removed;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (slot < 0 || slot >= MAP_SLOTS || (!stack.isEmpty()
                    && !CartographerBags.canStore((ServerLevel) owner.level(), stack))) return;
            storage.set(pageStart() + slot, stack);
        }

        @Override public void setChanged() { storage.changed(); }
        @Override public boolean stillValid(Player player) { return CartographerBagMenu.this.stillValid(player); }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return slot >= 0 && slot < MAP_SLOTS && !stack.isEmpty()
                    && CartographerBags.canStore((ServerLevel) owner.level(), stack);
        }

        @Override
        public void clearContent() {
            boolean changed = false;
            for (int slot = 0; slot < MAP_SLOTS; slot++) {
                if (!storage.take(pageStart() + slot).isEmpty()) changed = true;
            }
            if (changed) storage.changed();
        }
    }

    private final class NavigationContainer implements Container {
        private final ItemStack previous = button("cartographer_bag_previous",
                "container.govnoshevanie2.cartographer_bag.previous");
        private final ItemStack next = button("cartographer_bag_next",
                "container.govnoshevanie2.cartographer_bag.next");
        private final ItemStack clone = button(null, "container.govnoshevanie2.cartographer_bag.clone", Items.FILLED_MAP);
        private ItemStack pageLabel = ItemStack.EMPTY;
        private long labelPage = Long.MIN_VALUE;

        NavigationContainer() { refreshPageLabel(); }

        private ItemStack button(String model, String nameKey) {
            return button(model, nameKey, Items.ARROW);
        }

        private ItemStack button(String model, String nameKey, net.minecraft.world.item.Item item) {
            ItemStack stack = new ItemStack(item);
            if (model != null) stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id(model));
            stack.set(DataComponents.ITEM_NAME, Component.translatable(nameKey));
            return stack;
        }

        void refreshPageLabel() {
            if (labelPage == page) return;
            labelPage = page;
            pageLabel = new ItemStack(Items.PAPER);
            pageLabel.set(DataComponents.ITEM_NAME, Component.translatable(
                    "container.govnoshevanie2.cartographer_bag.page", page + 1));
        }

        @Override public int getContainerSize() { return 9; }
        @Override
        public Iterator<ItemStack> iterator() {
            return new Iterator<>() {
                private int slot;
                @Override public boolean hasNext() { return slot < 9; }
                @Override public ItemStack next() {
                    if (!hasNext()) throw new NoSuchElementException();
                    return getItem(slot++);
                }
            };
        }
        @Override public boolean isEmpty() { return false; }

        @Override
        public ItemStack getItem(int slot) {
            return switch (slot) {
                case 0 -> previous;
                case 2 -> clone;
                case 4 -> pageLabel;
                case 8 -> next;
                default -> ItemStack.EMPTY;
            };
        }

        @Override public ItemStack removeItem(int slot, int count) { return ItemStack.EMPTY; }
        @Override public ItemStack removeItemNoUpdate(int slot) { return ItemStack.EMPTY; }
        @Override public void setItem(int slot, ItemStack stack) { }
        @Override public void setChanged() { }
        @Override public boolean stillValid(Player player) { return player == owner; }
        @Override public boolean canPlaceItem(int slot, ItemStack stack) { return false; }
        @Override public void clearContent() { }
    }
}
