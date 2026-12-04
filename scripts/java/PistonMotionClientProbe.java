import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;

import java.nio.file.Files;

/** Vanilla-client capture of server-sent moving piston block entities during lodestone push and pull. */
public final class PistonMotionClientProbe implements ClientModInitializer {
    private static final BlockPos SOURCE = new BlockPos(-600, 317, 485);
    private static final BlockPos DESTINATION = SOURCE.east();
    private static final int MAX_TICKS = 1800;
    private final JsonArray samples = new JsonArray();
    private int ticks;
    private int cleanTicks;
    private boolean sawExtension;
    private boolean sawRetraction;
    private boolean finishing;
    private boolean capturedActive;
    private float extensionMin = 1.0F, extensionMax = 0.0F;
    private float retractionMin = 1.0F, retractionMax = 0.0F;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[piston-motion-client] waiting for lodestone piston fixture");
    }

    private void tick(Minecraft minecraft) {
        if (finishing) return;
        if (++ticks > MAX_TICKS) { finish(minecraft, false, "timeout"); return; }
        if (minecraft.level == null || !minecraft.level.hasChunkAt(SOURCE)) return;

        for (BlockPos pos : new BlockPos[] {SOURCE, DESTINATION}) {
            if (!(minecraft.level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving)
                    || !(moving.getMovedState().is(Blocks.LODESTONE)
                    || moving.getMovedState().is(Blocks.FURNACE)
                    || moving.getMovedState().is(Blocks.BEEHIVE) || moving.getMovedState().is(Blocks.BEE_NEST)
                    || moving.getMovedState().is(Blocks.NOTE_BLOCK)
                    && moving.getMovedState().getValue(NoteBlock.NOTE) > 0)) continue;
            Direction movement = moving.getMovementDirection();
            float progress = moving.getProgress(1.0F);
            if (!capturedActive && movement == Direction.EAST && progress >= 1 && sawExtension) {
                capturedActive = true;
                Screenshot.grab(minecraft.gameDirectory, "piston-motion-active.png",
                        minecraft.gameRenderer.mainRenderTarget(), 1, result -> {});
            }
            sawExtension |= movement == Direction.EAST;
            sawRetraction |= movement == Direction.WEST;
            if (movement == Direction.EAST) {
                extensionMin = Math.min(extensionMin, progress);
                extensionMax = Math.max(extensionMax, progress);
            } else if (movement == Direction.WEST) {
                retractionMin = Math.min(retractionMin, progress);
                retractionMax = Math.max(retractionMax, progress);
            }
            JsonObject sample = new JsonObject();
            sample.addProperty("tick", ticks);
            sample.addProperty("x", pos.getX());
            sample.addProperty("y", pos.getY());
            sample.addProperty("z", pos.getZ());
            sample.addProperty("movement", movement.getName());
            sample.addProperty("client_block_state", moving.getMovedState().toString());
            sample.addProperty("progress", progress);
            samples.add(sample);
        }

        var returned = minecraft.level.getBlockState(SOURCE);
        boolean correctReturn = Boolean.getBoolean("gv2.pistonBlockEntity") ? returned.is(Blocks.FURNACE) : Boolean.getBoolean("gv2.pistonCompact")
                ? returned.is(Blocks.BEEHIVE) || returned.is(Blocks.BEE_NEST) : returned.is(Blocks.LODESTONE);
        if (sawExtension && sawRetraction && correctReturn
                && minecraft.level.getBlockState(DESTINATION).isAir()) {
            if (++cleanTicks >= 30) finish(minecraft,
                    extensionMax > extensionMin && retractionMax > retractionMin, "completed");
        } else cleanTicks = 0;
    }

    private void finish(Minecraft minecraft, boolean passed, String reason) {
        if (finishing) return;
        finishing = true;
        JsonObject result = new JsonObject();
        result.addProperty("passed", passed);
        result.addProperty("reason", reason);
        result.addProperty("vanilla_moving_block_entity_observed", !samples.isEmpty());
        result.addProperty("active_screenshot", "screenshots/piston-motion-active.png");
        result.addProperty("saw_extension", sawExtension);
        result.addProperty("saw_sticky_retraction", sawRetraction);
        result.addProperty("extension_progress_min", extensionMin);
        result.addProperty("extension_progress_max", extensionMax);
        result.addProperty("retraction_progress_min", retractionMin);
        result.addProperty("retraction_progress_max", retractionMax);
        result.add("moving_block_entity_samples", samples);
        Screenshot.grab(minecraft.gameDirectory, "piston-motion.png", minecraft.gameRenderer.mainRenderTarget(), 1,
                (Component screenshotResult) -> {
                    minecraft.execute(() -> {
                        result.addProperty("screenshot", "screenshots/piston-motion.png");
                        result.addProperty("screenshot_result", screenshotResult.getString());
                        try { Files.writeString(minecraft.gameDirectory.toPath().resolve("piston-motion-client-result.json"), result.toString()); }
                        catch (Exception failure) { failure.printStackTrace(); }
                        System.out.println("GV2_PISTON_MOTION_CLIENT " + result);
                        minecraft.stop();
                    });
                });
    }
}
