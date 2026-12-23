package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.util.Map;

/** Uses the native client block-interaction path; no operating-system input. */
public final class WirelessRedstoneClientProbe implements ClientModInitializer {
    private int ticks, stage, wait;
    private boolean done;
    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }
    private void tick(Minecraft client) {
        if (done) return;
        try {
            if (++ticks > 1800) throw new AssertionError("client timeout");
            var player = client.player;
            if (player == null || client.level == null || client.gameMode == null || client.gui.screen() != null || client.gui.overlay() != null
                    || player.getY() < 200 || player.getY() > 203 || !client.level.hasChunkAt(new BlockPos(8, 201, 8))) return;
            if (++wait < 40) return;
            if (stage == 0) {
                var receiver = client.level.getBlockState(new BlockPos(8, 201, 8));
                var transmitter = client.level.getBlockState(new BlockPos(10, 201, 8));
                if (!(receiver.is(net.minecraft.world.level.block.Blocks.BEEHIVE) || receiver.is(net.minecraft.world.level.block.Blocks.BEE_NEST))
                        || !(transmitter.is(net.minecraft.world.level.block.Blocks.BEEHIVE) || transmitter.is(net.minecraft.world.level.block.Blocks.BEE_NEST))) return;
                require(total(client) == 3, "initial compass stack not synchronized");
                player.getInventory().setSelectedSlot(0);
                click(client, new BlockPos(8, 201, 8)); stage++; wait = 0;
            } else if (stage == 1) {
                require(total(client) == 3, "binding changed total compass count");
                int bound = -1;
                for (int i = 0; i < 9; i++) if (player.getInventory().getItem(i).has(DataComponents.LODESTONE_TRACKER)) bound = i;
                require(bound >= 0, "client did not receive a bound compass");
                player.getInventory().setSelectedSlot(bound);
                click(client, new BlockPos(10, 201, 8)); stage++; wait = 0;
            } else if (stage == 2) {
                require(total(client) == 3 && player.getMainHandItem().getCount()==3, "transmitter binding consumed or split the reusable compass stack");
                Screenshot.grab(client.gameDirectory, "wireless-redstone.png", client.gameRenderer.mainRenderTarget(), 1, ignored -> {});
                player.getInventory().setSelectedSlot(1);
                click(client, new BlockPos(10, 201, 8)); stage++; wait = 0;
            } else {
                int dropped = 0;
                for (var entity : client.level.entitiesForRendering()) {
                    if (entity instanceof net.minecraft.world.entity.item.ItemEntity item && item.getItem().is(Items.COMPASS)
                            && item.distanceToSqr(player) < 100) dropped += item.getItem().getCount();
                }
                require(total(client) + dropped == 3, "ejection total mismatch: inventory=" + total(client) + ", dropped=" + dropped
                        + ", player=" + player.position());
                require(dropped==0,"unlink spawned a duplicate reusable compass");
                finish(client, "PASS", "bound, linked and unlinked with the same reusable compass stack through native client interactions");
            }
        } catch (Throwable failure) { failure.printStackTrace(); finish(client, "FAIL", failure.toString()); }
    }
    private int total(Minecraft client) {
        int total = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            var stack = client.player.getInventory().getItem(i);
            if (stack.is(Items.COMPASS)) total += stack.getCount();
        }
        return total;
    }
    private void click(Minecraft client, BlockPos pos) {
        Vec3 point = Vec3.atCenterOf(pos).add(0, 0, -.5);
        Vec3 delta = point.subtract(client.player.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)));
        client.player.setYRot(yaw); client.player.setXRot(pitch);
        client.player.setYHeadRot(yaw);
        client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, new BlockHitResult(point, Direction.NORTH, pos, false));
    }
    private void finish(Minecraft client, String status, String reason) {
        if (done) return;
        done = true;
        try { Files.writeString(client.gameDirectory.toPath().resolve("wireless-client.json"),
                new Gson().toJson(Map.of("status", status, "reason", reason, "ticks", ticks))); }
        catch (Exception failure) { throw new RuntimeException(failure); }
        client.stop();
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
