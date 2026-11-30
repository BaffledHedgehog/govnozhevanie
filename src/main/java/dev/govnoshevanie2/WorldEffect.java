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
    private final ChunkPos chunk;
    private final net.minecraft.world.entity.Entity owner;

    WorldEffect(ServerLevel level, Vec3 center) {
        this(level,center,null);
    }

    WorldEffect(net.minecraft.world.entity.Entity owner){
        this((ServerLevel)owner.level(),owner.position(),owner);
    }

    private WorldEffect(ServerLevel level,Vec3 center,net.minecraft.world.entity.Entity owner){
        this.level = level;
        this.owner=owner;
        this.chunk = ChunkPos.containing(BlockPos.containing(center));
        new ManualAttachment(holder, level, owner==null?()->center:owner::position);
    }

    ItemDisplayElement model(String model, Vector3f scale) {
        var stack = new ItemStack(Content.PHASE_ECHO);
        stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id(model));
        var display = new ItemDisplayElement(stack);
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        display.setScale(scale);
        display.setBrightness(Brightness.FULL_BRIGHT);
        display.setShadowRadius(0);
        display.setShadowStrength(0);
        // The private outline mask carries smooth circle coverage and depth. Its
        // post composite never writes scene depth or hides translucent terrain.
        if (model.equals("crimson_ring") || model.equals("crimson_charge") || model.equals("crimson_flash")) {
            display.setGlowing(true);
            display.setGlowColorOverride(0xDA092E);
        }
        display.setDisplaySize(Math.max(4, scale.x), Math.max(4, scale.z));
        display.setViewRange(32);
        holder.addElement(display);
        return display;
    }

    void tick(int age) {
        if (age % 10 == 0) viewers();
        holder.tick();
    }

    private void viewers() {
        var players = PlayerLookup.tracking(level, owner==null?chunk:ChunkPos.containing(owner.blockPosition()));
        for (var connection : List.copyOf(holder.getWatchingPlayers()))
            if (!players.contains(connection.player)) holder.stopWatching(connection);
        for (var player : players) holder.startWatching(player);
    }

    @Override public void close() { holder.destroy(); }
}
