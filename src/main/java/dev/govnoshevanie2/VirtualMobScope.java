package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.EntityAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.ArrayList;
import java.util.List;

/** Private outline copies for mobs whose invisible client shell has no renderable model. */
final class VirtualMobScope implements AutoCloseable {
    private final Mob mob;
    private ElementHolder holder;
    private EntityAttachment attachment;
    private ItemDisplayElement[] copies;
    VirtualMobScope(Mob mob) { this.mob = mob; }
    void update(List<ServerGamePacketListenerImpl> viewers, ItemDisplayElement[] original) {
        var watching = new ArrayList<ServerGamePacketListenerImpl>();
        for (var viewer : viewers) if (TelescopeVision.isTarget(viewer.player, mob)) watching.add(viewer);
        if (watching.isEmpty()) { close(); return; }
        if (holder == null) {
            holder = new ElementHolder(); copies = new ItemDisplayElement[original.length];
            for (int i = 0; i < original.length; i++) {
                var stack = original[i].getItem().copy();
                var model = stack.get(DataComponents.ITEM_MODEL);
                stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id(model.getPath() + "_scope"));
                var copy = copies[i] = new ItemDisplayElement(stack);
                copy.setItemDisplayContext(ItemDisplayContext.NONE);
                copy.setDisplaySize(0, 0); copy.setViewRange(32);
                copy.setInterpolationDuration(1); copy.setTeleportDuration(3);
                copy.setGlowing(true); copy.setGlowColorOverride(0xFF55FF);
                holder.addElement(copy);
            }
            attachment = EntityAttachment.of(holder, mob);
        }
        for (int i = 0; i < original.length; i++) {
            copies[i].setYaw(original[i].getYaw());
            copies[i].setScale(new Vector3f(original[i].getScale()));
            copies[i].setLeftRotation(new Quaternionf(original[i].getLeftRotation()));
            copies[i].setTranslation(new Vector3f(original[i].getTranslation()));
            copies[i].startInterpolationIfDirty();
        }
        attachment.updateCurrentlyTracking(watching); holder.tick();
    }
    public void close() {
        if (holder == null) return;
        attachment.destroy(); holder.destroy(); holder = null; attachment = null; copies = null;
    }
}
