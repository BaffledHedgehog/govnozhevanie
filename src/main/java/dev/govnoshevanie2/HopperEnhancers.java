package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;

/** One static Polymer display per upgrade; only load/unload/install events manage its lifetime. */
public final class HopperEnhancers {
    static final AttachmentType<ElementHolder> VISUAL = AttachmentRegistry.create(Govnoshevanie2.id("hopper_enhancer_visual"));
    private static final IdentityHashMap<ServerLevel, ArrayDeque<HopperBlockEntity>> PENDING = new IdentityHashMap<>();
    private HopperEnhancers() {}
    public static void initialize() {
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register((entity, level) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            // Chunk integration and attachment restoration may not have completed inside this callback.
            if (entity instanceof HopperBlockEntity hopper)
                PENDING.computeIfAbsent(level, ignored -> new ArrayDeque<>()).addLast(hopper);
        });
        ServerBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((entity, level) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            if (entity instanceof HopperBlockEntity hopper) hide(hopper);
        });
        ServerTickEvents.END_LEVEL_TICK.register(HopperEnhancers::processPending);
        ServerLevelEvents.UNLOAD.register((server, level) -> PENDING.remove(level));
    }
    static void processPending(ServerLevel level) {
        var pending = PENDING.get(level);
        if (pending == null) return;
        // Creating a Polymer attachment can integrate another chunk and enqueue
        // more hoppers reentrantly. Consume only this tick's original batch.
        int remaining = pending.size();
        while (remaining-- > 0) {
            var hopper = pending.removeFirst();
            if (!hopper.isRemoved() && enhanced(hopper) && !show(hopper, level))
                pending.addLast(hopper);
        }
        if (pending.isEmpty()) PENDING.remove(level);
    }
    public static boolean enhanced(HopperBlockEntity hopper) {
        return Boolean.TRUE.equals(((AttachmentTarget) hopper).getAttached(HopperEnhancerItem.ENHANCED));
    }
    static void install(HopperBlockEntity hopper) {
        ((AttachmentTarget) hopper).setAttached(HopperEnhancerItem.ENHANCED, true);
        hopper.setChanged();
        if (hopper.getLevel() instanceof ServerLevel level) show(hopper, level);
    }
    private static boolean show(HopperBlockEntity hopper, ServerLevel level) {
        var data = (AttachmentTarget) hopper;
        if (data.hasAttached(VISUAL)) return true;
        var pos = hopper.getBlockPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        var holder = new ElementHolder();
        var stack = new ItemStack(Content.HOPPER_ENHANCER);
        stack.set(DataComponents.ITEM_MODEL, HopperEnhancerItem.PLACED_MODEL);
        var display = new ItemDisplayElement(stack);
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        display.setShadowRadius(0); display.setShadowStrength(0);
        holder.addElement(display);
        new ChunkAttachment(holder, chunk, new Vec3(pos.getX() + .5, pos.getY() + .7, pos.getZ() + .5), false);
        data.setAttached(VISUAL, holder);
        return true;
    }
    private static void hide(HopperBlockEntity hopper) {
        var holder = ((AttachmentTarget) hopper).removeAttached(VISUAL);
        if (holder != null) holder.destroy();
    }
    public static void removed(HopperBlockEntity hopper) {
        if (!enhanced(hopper)) return;
        ((AttachmentTarget) hopper).removeAttached(HopperEnhancerItem.ENHANCED);
        hide(hopper);
        if (hopper.getLevel() instanceof ServerLevel level)
            Block.popResource(level, hopper.getBlockPos(), new ItemStack(Content.HOPPER_ENHANCER));
    }
}
