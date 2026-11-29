package dev.govnoshevanie2;

import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Native frames tick only while loaded; elapsed unloaded time never creates a burst of item entities. */
public final class UnloadingFrames {
    static final int INTERVAL = 20;
    // Native source containers may consult their destination when authorizing extraction.
    private static final Container WORLD_OUTPUT = new SimpleContainer(1);

    private UnloadingFrames() {}

    public static void mark(ItemFrame frame) {
        ((AttachmentTarget) frame).setAttached(UnloadingFrameItem.NEXT_WORK, frame.level().getGameTime() + INTERVAL);
    }

    public static boolean isUnloading(ItemFrame frame) {
        return ((AttachmentTarget) frame).hasAttached(UnloadingFrameItem.NEXT_WORK);
    }

    public static void tick(ItemFrame frame) {
        if (frame.isRemoved() || !(frame.level() instanceof ServerLevel level)) return;
        var target = (AttachmentTarget) frame;
        Long next = target.getAttached(UnloadingFrameItem.NEXT_WORK);
        if (next == null) return;
        long now = level.getGameTime();
        if (now < next && next - now <= INTERVAL) return;
        // Arm before attempting work: neither failures nor reentrant callbacks can duplicate an attempt.
        target.setAttached(UnloadingFrameItem.NEXT_WORK, now + INTERVAL);
        unload(level, frame);
    }

    static boolean unload(ServerLevel level, ItemFrame frame) {
        var face = frame.getDirection();
        BlockPos support = frame.getPos().relative(face.getOpposite());
        Container source = MachineInventory.containerAt(level, support);
        if (source == null) return false;
        int slot = MachineInventory.extractionSlot(source, WORLD_OUTPUT, face, frame.getItem());
        if (slot < 0) return false;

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
        return true;
    }
}
