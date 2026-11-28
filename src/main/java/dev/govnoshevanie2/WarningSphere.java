package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;

/** The academy's sphere mesh and translucent material, adapted to Polymer 26.3. */
final class WarningSphere implements AutoCloseable {
    private final ServerLevel level;
    private final Vec3 center;
    private final ElementHolder holder = new ElementHolder();
    private final ItemDisplayElement display;
    private int age;

    WarningSphere(ServerLevel level, Vec3 center) {
        this.level = level; this.center = center;
        var stack = new ItemStack(Content.SCOPE_CONTROL);
        stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("warning_sphere"));
        display = new ItemDisplayElement(stack);
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        display.setDisplaySize(4, 4);
        display.setViewRange(32);
        display.setBrightness(new net.minecraft.util.Brightness(15, 15));
        display.setInterpolationDuration(1);
        display.setScale(new Vector3f(0));
        holder.addElement(display);
        new ManualAttachment(holder, level, () -> center);
        refreshViewers(); holder.tick();
        level.playSound(null, center.x, center.y, center.z, Content.CREEPER_CHARGE_SPHERE,
                net.minecraft.sounds.SoundSource.HOSTILE, 1F, 1F);
    }

    boolean tick() {
        age++;
        if (age >= 40) return true;
        if (age % 10 == 0) refreshViewers();
        if (age <= 30) {
            display.setScale(new Vector3f(4 * age / 30f));
            display.startInterpolation(); holder.tick();
        }
        return false;
    }

    private void refreshViewers() {
        var players = PlayerLookup.tracking(level, ChunkPos.containing(net.minecraft.core.BlockPos.containing(center)));
        for (var connection : List.copyOf(holder.getWatchingPlayers()))
            if (!players.contains(connection.player)) holder.stopWatching(connection);
        for (var player : players) holder.startWatching(player);
    }

    Vec3 center() { return center; }
    double radius() { return display.getScale().x() * .5; }
    @Override public void close() { holder.destroy(); }
}
