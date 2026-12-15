package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Native frames tick only while loaded; elapsed unloaded time never creates a burst of item entities. */
public final class UnloadingFrames {
    static final int INTERVAL = 1;
    private static final AttachmentType<ElementHolder> VISUAL = AttachmentRegistry.create(Govnoshevanie2.id("unloading_frame_visual"));
    // Native source containers may consult their destination when authorizing extraction.
    private static final Container WORLD_OUTPUT = new SimpleContainer(1);
    private static final Map<ServerLevel, LinkedHashMap<MachineInventory.ContainerKey, GroupState>> GROUP_STATES = new WeakHashMap<>();
    private static final int MAX_TRACKED_CONTAINERS = 512;

    private UnloadingFrames() {}

    public static void initialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            if (entity instanceof ItemFrame frame && isUnloading(frame)) show(frame, level);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            if (entity instanceof ItemFrame frame) hide(frame);
        });
    }

    public static void mark(ItemFrame frame, boolean slow) {
        ((AttachmentTarget) frame).setAttached(UnloadingFrameItem.NEXT_WORK, frame.level().getGameTime() + INTERVAL);
        AttachmentTarget data = (AttachmentTarget) frame;
        if (slow) data.setAttached(UnloadingFrameItem.SLOW_MODE, true);
        else data.removeAttached(UnloadingFrameItem.SLOW_MODE);
    }

    public static void mark(ItemFrame frame) {
        mark(frame, false);
    }

    public static boolean isUnloading(ItemFrame frame) {
        return ((AttachmentTarget) frame).hasAttached(UnloadingFrameItem.NEXT_WORK);
    }

    public static boolean isSlow(ItemFrame frame) {
        return Boolean.TRUE.equals(((AttachmentTarget) frame).getAttached(UnloadingFrameItem.SLOW_MODE));
    }

    public static void tick(ItemFrame frame) {
        if (frame.isRemoved() || !(frame.level() instanceof ServerLevel level)) return;
        if (isUnloading(frame)) show(frame, level);
        var target = (AttachmentTarget) frame;
        Long next = target.getAttached(UnloadingFrameItem.NEXT_WORK);
        if (next == null) return;
        long now = level.getGameTime();
        if (now < next && next - now <= INTERVAL) return;
        BlockPos support = supportOf(frame);
        MachineInventory.ContainerKey key = MachineInventory.containerKeyAt(level, support);
        Container source = key == null ? null : MachineInventory.containerAt(level, support);
        List<ItemFrame> group = source == null ? List.of(frame) : framesAtContainer(level, key, frame);
        long following = now + INTERVAL;
        // Every frame on this container shares one cadence, including frames added mid-cycle.
        for (ItemFrame member : group) {
            ((AttachmentTarget) member).setAttached(UnloadingFrameItem.NEXT_WORK, following);
        }
        if (source != null) unloadGroup(level, source, group, groupState(level, key));
    }

    private static void show(ItemFrame frame, ServerLevel level) {
        var data = (AttachmentTarget) frame;
        if (data.hasAttached(VISUAL) || frame.isRemoved()) return;
        BlockPos pos = frame.getPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return;
        var face = frame.getDirection();
        ItemStack stack = new ItemStack(Content.UNLOADING_FRAME_ARROW);
        stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id(isSlow(frame)
                ? "slow_unloading_frame_arrow" : "unloading_frame_arrow"));
        var display = new ItemDisplayElement(stack);
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        display.setShadowRadius(0);
        display.setShadowStrength(0);
        display.setScale(new org.joml.Vector3f(1f));
        var rotation = new Quaternionf().rotationTo(0, 0, 1, face.getStepX(), face.getStepY(), face.getStepZ());
        display.setTranslation(new org.joml.Vector3f(0, -.10f, 0).rotate(rotation));
        display.setLeftRotation(rotation);
        var holder = new ElementHolder();
        holder.addElement(display);
        new ChunkAttachment(holder, chunk, frame.position().add(face.getStepX() * .09,
                face.getStepY() * .09, face.getStepZ() * .09), false);
        data.setAttached(VISUAL, holder);
    }

    private static void hide(ItemFrame frame) {
        ElementHolder holder = ((AttachmentTarget) frame).removeAttached(VISUAL);
        if (holder != null) holder.destroy();
    }

    static boolean unload(ServerLevel level, ItemFrame frame) {
        if (frame.isRemoved() || frame.level() != level || !isUnloading(frame)) return false;
        BlockPos support = supportOf(frame);
        MachineInventory.ContainerKey key = MachineInventory.containerKeyAt(level, support);
        if (key == null) return false;
        Container source = MachineInventory.containerAt(level, support);
        if (source == null) return false;
        List<ItemFrame> group = framesAtContainer(level, key, frame);
        return unloadGroup(level, source, group, groupState(level, key));
    }

    private static BlockPos supportOf(ItemFrame frame) {
        return frame.getPos().relative(frame.getDirection().getOpposite());
    }

    private static List<ItemFrame> framesAtContainer(ServerLevel level,
                                                      MachineInventory.ContainerKey key, ItemFrame current) {
        List<ItemFrame> frames = new ArrayList<>(level.getEntitiesOfClass(ItemFrame.class,
                containerSearchBox(key), frame -> !frame.isRemoved() && isUnloading(frame)
                        && key.equals(MachineInventory.containerKeyAt(level, supportOf(frame)))));
        if (!frames.contains(current)) frames.add(current);
        frames.sort(Comparator.comparingInt(ItemFrame::getId));
        return frames;
    }

    private static AABB containerSearchBox(MachineInventory.ContainerKey key) {
        BlockPos first = BlockPos.of(key.first());
        BlockPos second = BlockPos.of(key.second());
        return new AABB(Math.min(first.getX(), second.getX()), Math.min(first.getY(), second.getY()),
                Math.min(first.getZ(), second.getZ()), Math.max(first.getX(), second.getX()) + 1.0,
                Math.max(first.getY(), second.getY()) + 1.0, Math.max(first.getZ(), second.getZ()) + 1.0)
                .inflate(1.0);
    }

    private static GroupState groupState(ServerLevel level, MachineInventory.ContainerKey key) {
        LinkedHashMap<MachineInventory.ContainerKey, GroupState> states = GROUP_STATES.computeIfAbsent(level,
                ignored -> new LinkedHashMap<>(16, .75f, true));
        GroupState state = states.computeIfAbsent(key, ignored -> new GroupState());
        while (states.size() > MAX_TRACKED_CONTAINERS) {
            states.remove(states.keySet().iterator().next());
        }
        return state;
    }

    private static boolean unloadGroup(ServerLevel level, Container source, List<ItemFrame> group, GroupState state) {
        if (group.isEmpty()) return false;
        List<ItemFrame> searchOrder = rotate(group, state.nextFrameId);
        int slot = -1;
        ItemFrame selectedFrame = null;
        for (ItemFrame frame : searchOrder) {
            if (frame.isRemoved() || !isUnloading(frame) || !canDeliver(level, frame)) continue;
            int candidateSlot = extractionSlotForFrame(source, frame);
            if (candidateSlot >= 0 && canOutputAt(level, frame, source.getItem(candidateSlot))) {
                slot = candidateSlot;
                selectedFrame = frame;
                break;
            }
        }
        if (slot < 0) return false;

        ItemStack original = source.getItem(slot).copy();
        boolean slow = isSlow(selectedFrame);
        int amount = slow ? 1 : Math.min(original.getCount(), original.getMaxStackSize());
        if (amount <= 0) return false;
        List<ItemFrame> recipients = new ArrayList<>();
        for (ItemFrame frame : group) {
            if (frame.isRemoved() || !isUnloading(frame) || isSlow(frame) != slow
                    || !canDeliver(level, frame)) continue;
            if (canExtractSelectedSlot(source, frame, slot)
                    && canOutputAt(level, frame, source.getItem(slot))) recipients.add(frame);
        }
        if (slow) {
            recipients.clear();
            if (!selectedFrame.isRemoved() && isUnloading(selectedFrame) && canDeliver(level, selectedFrame)
                    && canExtractSelectedSlot(source, selectedFrame, slot)
                    && canOutputAt(level, selectedFrame, source.getItem(slot))) recipients.add(selectedFrame);
        }
        if (recipients.isEmpty()) return false;
        List<ItemFrame> allocationOrder = rotate(recipients, state.nextFrameId);

        int each = amount / allocationOrder.size();
        int remainder = amount % allocationOrder.size();
        List<ItemEntity> pending = new ArrayList<>(Math.min(amount, allocationOrder.size()));
        for (int i = 0; i < allocationOrder.size(); i++) {
            int count = each + (i < remainder ? 1 : 0);
            if (count == 0) continue;
            ItemFrame frame = allocationOrder.get(i);
            Vec3 position = outputPosition(frame);
            ItemEntity item = new ItemEntity(level, position.x, position.y, position.z, original.copyWithCount(count));
            var box = item.getBoundingBox();
            if (!level.hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ),
                    BlockPos.containing(box.maxX, box.maxY, box.maxZ)) || !level.noCollision(item, box)) return false;
            item.setDefaultPickUpDelay();
            item.setDeltaMovement(Vec3.ZERO);
            pending.add(item);
        }
        int selectedIndex = searchOrder.indexOf(selectedFrame);
        int nextFrameId = searchOrder.get((selectedIndex + 1) % searchOrder.size()).getId();

        // Register every recipient before touching the source, so a refused spawn cannot lose a partial share.
        List<ItemEntity> registered = new ArrayList<>(pending.size());
        for (ItemEntity item : pending) {
            if (!level.addFreshEntity(item)) {
                registered.forEach(ItemEntity::discard);
                return false;
            }
            registered.add(item);
        }
        ItemStack current = source.getItem(slot);
        if (current.getCount() != original.getCount() || !ItemStack.isSameItemSameComponents(current, original)) {
            registered.forEach(ItemEntity::discard);
            return false;
        }
        ItemStack extracted = source.removeItem(slot, amount);
        if (extracted.getCount() != amount || !ItemStack.isSameItemSameComponents(extracted, original)) {
            registered.forEach(ItemEntity::discard);
            restoreUnexpectedExtraction(source, slot, original, extracted);
            return false;
        }
        state.nextFrameId = nextFrameId;
        source.setChanged();
        BlockPos support = supportOf(allocationOrder.getFirst());
        level.updateNeighbourForOutputSignal(support, level.getBlockState(support).getBlock());
        if (source instanceof AbstractFurnaceBlockEntity furnace)
            furnace.getRecipesToAwardAndPopExperience(level, allocationOrder.getFirst().position());
        return true;
    }

    private static void restoreUnexpectedExtraction(Container source, int slot, ItemStack original,
                                                    ItemStack extracted) {
        if (!extracted.isEmpty() && !ItemStack.isSameItemSameComponents(extracted, original)) return;
        ItemStack current = source.getItem(slot);
        if (current.isEmpty()) {
            source.setItem(slot, original.copy());
            source.setChanged();
        } else if (ItemStack.isSameItemSameComponents(current, original)
                && current.getCount() + extracted.getCount() == original.getCount()) {
            current.grow(extracted.getCount());
            source.setChanged();
        }
    }

    private static int extractionSlotForFrame(Container source, ItemFrame frame) {
        ItemStack filter = frame.getItem();
        return MachineInventory.extractionSlot(source, WORLD_OUTPUT, frame.getDirection(),
                stack -> filter.isEmpty() || stack.is(filter.getItem()));
    }

    private static boolean canExtractSelectedSlot(Container source, ItemFrame frame, int slot) {
        ItemStack filter = frame.getItem();
        return MachineInventory.canExtractSlot(source, WORLD_OUTPUT, slot, frame.getDirection(),
                stack -> filter.isEmpty() || stack.is(filter.getItem()));
    }

    private static boolean canOutputAt(ServerLevel level, ItemFrame frame, ItemStack stack) {
        if (stack.isEmpty()) return false;
        Vec3 position = outputPosition(frame);
        ItemEntity preview = new ItemEntity(level, position.x, position.y, position.z, stack.copyWithCount(1));
        var box = preview.getBoundingBox();
        return level.hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ)) && level.noCollision(preview, box);
    }

    private static Vec3 outputPosition(ItemFrame frame) {
        var face=frame.getDirection();
        return Vec3.atCenterOf(frame.getPos()).add(face.getStepX()*.25,face.getStepY()*.125,face.getStepZ()*.25);
    }

    private static List<ItemFrame> rotate(List<ItemFrame> sorted, int nextFrameId) {
        if (sorted.size() < 2) return sorted;
        int first = 0;
        while (first < sorted.size() && sorted.get(first).getId() < nextFrameId) first++;
        if (first == sorted.size()) first = 0;
        if (first == 0) return sorted;
        List<ItemFrame> rotated = new ArrayList<>(sorted.size());
        rotated.addAll(sorted.subList(first, sorted.size()));
        rotated.addAll(sorted.subList(0, first));
        return rotated;
    }

    private static final class GroupState {
        private int nextFrameId;
    }

    /** Avoid adding another item to a backed-up belt below this frame. */
    private static boolean beltColumnSaturated(ServerLevel level, ItemFrame frame) {
        BlockPos belt = conveyorBelow(level, frame);
        if (belt == null) return false;
        AABB cell = new AABB(belt.getX(), belt.getY() + 1, belt.getZ(),
                belt.getX() + 1, belt.getY() + 2, belt.getZ() + 1);
        return level.getEntitiesOfClass(ItemEntity.class, cell, e -> !e.isRemoved()).size() > 4;
    }

    private static boolean canDeliver(ServerLevel level, ItemFrame frame) {
        if (!isSlow(frame)) return !beltColumnSaturated(level, frame);
        BlockPos belt = conveyorBelow(level, frame);
        return belt == null || !Conveyors.hasResidentItem(level, belt);
    }

    private static BlockPos conveyorBelow(ServerLevel level, ItemFrame frame) {
        BlockPos origin = frame.getPos();
        for (int y = origin.getY() - 1; y >= level.getMinY(); y--) {
            BlockPos pos = new BlockPos(origin.getX(), y, origin.getZ());
            if (!level.hasChunkAt(pos)) return null;
            BlockState state = level.getBlockState(pos);
            if (Conveyors.isConveyor(state)) return pos;
            if (!state.getCollisionShape(level, pos).isEmpty()) return null;
        }
        return null;
    }
}
