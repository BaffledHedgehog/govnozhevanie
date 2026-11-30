package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/** Console-only native entity-load check. */
public final class EndElytraProbe implements ModInitializer {
    private int ticks;
    private final List<Entity> spawned = new ArrayList<>();
    private ServerLevel end;
    private ItemFrame endFrame, normalFrame, overworldFrame;
    private ArmorStand stand;
    private ItemEntity loose;
    private boolean endForced, overworldForced;
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ++ticks;
            if (ticks != 80 && ticks != 120) return;
            try {
                if (ticks == 80) {
                end = server.getLevel(Level.END);
                endForced = end.getForceLoadedChunks().contains(0L);
                overworldForced = server.overworld().getForceLoadedChunks().contains(0L);
                end.setChunkForced(0, 0, true);
                server.overworld().setChunkForced(0, 0, true);
                end.getChunk(0, 0);
                endFrame = frame(end, new ItemStack(Items.ELYTRA));
                stand = new ArmorStand(end, .5, 90, .5);
                stand.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
                stand.setNoGravity(true);
                spawn(end, stand);
                normalFrame = frame(end, new ItemStack(Items.DIAMOND));
                overworldFrame = frame(server.overworld(), new ItemStack(Items.ELYTRA));
                loose = new ItemEntity(end, .5, 90, .5, new ItemStack(Items.ELYTRA));
                spawn(end, loose);
                return;
                }
                require(endFrame.getItem().isEmpty(), "End frame elytra removed: " + end.dimension());
                require(stand.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "End armor stand elytra removed");
                require(normalFrame.getItem().is(Items.DIAMOND), "other frame items retained");
                require(overworldFrame.getItem().is(Items.ELYTRA), "Overworld elytra retained");
                require(loose.getItem().is(Items.ELYTRA), "loose elytra retained");
                System.out.println("GV2_END_ELYTRA PASS: 5 native load checks");
            } catch (Throwable failure) {
                System.out.println("GV2_END_ELYTRA FAIL: " + failure);
                failure.printStackTrace();
            } finally {
                if (ticks == 80 && spawned.size() == 5) return;
                spawned.forEach(Entity::discard);
                if (end != null && !endForced) end.setChunkForced(0, 0, false);
                if (!overworldForced) server.overworld().setChunkForced(0, 0, false);
                server.halt(false);
            }
        });
    }
    private ItemFrame frame(ServerLevel level, ItemStack stack) {
        level.getChunk(0, 0);
        var frame = new ItemFrame(level, new BlockPos(1, 90, 0), Direction.WEST);
        frame.setItem(stack, false);
        spawn(level, frame);
        return frame;
    }
    private void spawn(ServerLevel level, Entity entity) {
        require(level.addFreshEntity(entity), "entity added");
        spawned.add(entity);
    }
    private void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
