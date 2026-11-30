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

/** Native frames tick only while loaded; elapsed unloaded time never creates a burst of item entities. */
public final class UnloadingFrames {
    static final int INTERVAL = 20;
    private static final AttachmentType<ElementHolder> VISUAL = AttachmentRegistry.create(Govnoshevanie2.id("unloading_frame_visual"));
    // Native source containers may consult their destination when authorizing extraction.
    private static final Container WORLD_OUTPUT = new SimpleContainer(1);

    private UnloadingFrames() {}

    public static void initialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof ItemFrame frame && isUnloading(frame)) show(frame, level);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof ItemFrame frame) hide(frame);
        });
    }

    public static void mark(ItemFrame frame) {
        ((AttachmentTarget) frame).setAttached(UnloadingFrameItem.NEXT_WORK, frame.level().getGameTime() + INTERVAL);
    }

    public static boolean isUnloading(ItemFrame frame) {
        return ((AttachmentTarget) frame).hasAttached(UnloadingFrameItem.NEXT_WORK);
    }

    public static void tick(ItemFrame frame) {
        if (frame.isRemoved() || !(frame.level() instanceof ServerLevel level)) return;
        if (isUnloading(frame)) show(frame, level);
        var target = (AttachmentTarget) frame;
        Long next = target.getAttached(UnloadingFrameItem.NEXT_WORK);
        if (next == null) return;
        long now = level.getGameTime();
        if (now < next && next - now <= INTERVAL) return;
        // Arm before attempting work: neither failures nor reentrant callbacks can duplicate an attempt.
        target.setAttached(UnloadingFrameItem.NEXT_WORK, now + INTERVAL);
        unload(level, frame);
    }

    private static void show(ItemFrame frame, ServerLevel level) {
        var data = (AttachmentTarget) frame;
        if (data.hasAttached(VISUAL) || frame.isRemoved()) return;
        BlockPos pos = frame.getPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return;
        var face = frame.getDirection();
        ItemStack stack = new ItemStack(Content.UNLOADING_FRAME_ARROW);
        stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("unloading_frame_arrow"));
        var display = new ItemDisplayElement(stack);
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        display.setShadowRadius(0);
        display.setShadowStrength(0);
        display.setScale(new org.joml.Vector3f(.5f));
        var rotation = new Quaternionf().rotationTo(0, 0, 1, face.getStepX(), face.getStepY(), face.getStepZ());
        display.setTranslation(new org.joml.Vector3f(0, -.28f, 0).rotate(rotation));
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
        var face = frame.getDirection();
        BlockPos support = frame.getPos().relative(face.getOpposite());
        Container source = MachineInventory.containerAt(level, support);
        if (source == null) return false;
        int slot = MachineInventory.extractionSlot(source, WORLD_OUTPUT, face, frame.getItem());
        if (slot < 0) return false;
        if (beltColumnSaturated(level, frame)) return false;

        Vec3 position = frame.position().add(face.getStepX() * .3, face.getStepY() * .3 - .125, face.getStepZ() * .3);
        ItemStack original = source.getItem(slot);
        int originalCount = original.getCount();
        int amount = Math.min(originalCount, original.getMaxStackSize());
        var item = new ItemEntity(level, position.x, position.y, position.z, original.copyWithCount(amount));
        var box = item.getBoundingBox();
        if (!level.hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ)) || !level.noCollision(item, box)) return false;

        item.setDefaultPickUpDelay();
        item.setDeltaMovement(face.getStepX() * .18, .08 + face.getStepY() * .18, face.getStepZ() * .18);
        // Registration may be refused. Do not mutate a source (including native container side effects)
        // until it succeeds; all of this runs on the server thread before any entity can be picked up.
        if (!level.addFreshEntity(item)) return false;
        ItemStack current = source.getItem(slot);
        if (current.getCount() != originalCount || !ItemStack.isSameItemSameComponents(current, item.getItem())) {
            item.discard();
            return false;
        }
        ItemStack extracted = source.removeItem(slot, amount);
        if (extracted.isEmpty()) { item.discard(); return false; }
        item.setItem(extracted);
        source.setChanged();
        level.updateNeighbourForOutputSignal(support, level.getBlockState(support).getBlock());
        if (source instanceof AbstractFurnaceBlockEntity furnace)
            furnace.getRecipesToAwardAndPopExperience(level, frame.position());
        return true;
    }

    /** Avoid adding another item to a backed-up belt below this frame. */
    private static boolean beltColumnSaturated(ServerLevel level, ItemFrame frame) {
        BlockPos origin = frame.getPos();
        for (int y = origin.getY() - 1; y >= level.getMinY(); y--) {
            BlockPos pos = new BlockPos(origin.getX(), y, origin.getZ());
            if (!level.hasChunkAt(pos)) return false;
            BlockState state = level.getBlockState(pos);
            if (state.is(Content.MECHANICAL_CONVEYOR)) {
                AABB cell = new AABB(pos.getX(), pos.getY() + 1, pos.getZ(),
                        pos.getX() + 1, pos.getY() + 2, pos.getZ() + 1);
                return level.getEntitiesOfClass(ItemEntity.class, cell, e -> !e.isRemoved()).size() > 4;
            }
            if (!state.getCollisionShape(level, pos).isEmpty()) return false;
        }
        return false;
    }
}
