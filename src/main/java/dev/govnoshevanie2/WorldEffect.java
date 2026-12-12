package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;

/** Stationary Polymer effect: viewers follow native chunk tracking, never a global player scan. */
final class WorldEffect implements AutoCloseable {
    final ElementHolder holder = new ElementHolder();
    private final ServerLevel level;
    private final java.util.function.Supplier<Vec3> trackingCenter;

    WorldEffect(ServerLevel level, Vec3 center) {
        this(level,center,null,()->center);
    }

    WorldEffect(net.minecraft.world.entity.Entity owner){
        this((ServerLevel)owner.level(),owner.position(),owner,owner::position);
    }

    WorldEffect(ServerLevel level,Vec3 center,java.util.function.Supplier<Vec3> trackingCenter){
        this(level,center,null,trackingCenter);
    }

    private WorldEffect(ServerLevel level,Vec3 center,net.minecraft.world.entity.Entity owner,java.util.function.Supplier<Vec3> trackingCenter){
        this.level = level;
        this.trackingCenter=trackingCenter;
        new ManualAttachment(holder, level, owner==null?()->center:owner::position);
    }

    ItemDisplayElement model(String model, Vector3f scale) {
        return model(model, scale, display -> {});
    }

    ItemDisplayElement model(String model, Vector3f scale, java.util.function.Consumer<ItemDisplayElement> configure) {
        var stack = new ItemStack(Content.PHASE_ECHO);
        stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id(model));
        var display = new ItemDisplayElement(stack);
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        display.setScale(scale);
        display.setBrightness(Brightness.FULL_BRIGHT);
        display.setShadowRadius(0);
        display.setShadowStrength(0);
        display.setDisplaySize(Math.max(4, scale.x), Math.max(4, scale.z));
        display.setViewRange(32);
        configure.accept(display);
        holder.addElement(display);
        return display;
    }

    void tick(int age) {
        if (age % 10 == 0) viewers();
        holder.tick();
    }

    private void viewers() {
        var players = PlayerLookup.tracking(level, ChunkPos.containing(BlockPos.containing(trackingCenter.get())));
        for (var connection : List.copyOf(holder.getWatchingPlayers()))
            if (!players.contains(connection.player)) holder.stopWatching(connection);
        for (var player : players) holder.startWatching(player);
    }

    @Override public void close() { holder.destroy(); }
}
