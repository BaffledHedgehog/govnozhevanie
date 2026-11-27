import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;

/** Dev-only client harness for capturing actual spyglass rendering against the probe server. */
public final class ScopeRenderClientProbe implements ClientModInitializer {
    private static final int START_USE_AT = 80;
    private static final int ACTIVE_CAPTURE_AT = 140;
    private static final int RELEASE_AT = 160;
    private static final int IDLE_CAPTURE_AT = 180;
    private static final int STOP_AT = 460;
    private static final Identifier REACTING_SPYGLASS_MODEL = Identifier.fromNamespaceAndPath(
            "govnoshevanie2", "reacting_spyglass");

    private int readyTicks;
    private int waitLogTicks;
    private boolean started;
    private boolean activeCaptureRequested;
    private boolean idleCaptureRequested;
    private boolean activeCaptureComplete;
    private boolean idleCaptureComplete;
    private boolean stopped;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[scope-render-probe] registered; waiting for connected player, loaded position and selected spyglass");
    }

    private void tick(Minecraft minecraft) {
        if (stopped) return;
        waitLogTicks++;
        if (waitLogTicks > 1800) {
            stopped = true;
            System.err.println("[scope-render-probe] timed out; stopping isolated client");
            minecraft.stop();
            return;
        }

        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED) {
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
            System.out.println("[scope-render-probe] enabled server resource pack acceptance");
        }

        if (minecraft.player == null || minecraft.level == null) return;
        if (minecraft.gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
            minecraft.gui.setScreen(null);
        }
        if (minecraft.gui.screen() instanceof net.minecraft.client.gui.screens.DeathScreen && waitLogTicks % 20 == 0) {
            minecraft.player.respawn();
            return;
        }
        if (minecraft.gui.screen() != null) {
            if (waitLogTicks % 100 == 0) {
                System.out.println("[scope-render-probe] waiting for screen to close: " + minecraft.gui.screen().getClass().getName());
            }
            return;
        }
        if (!minecraft.level.hasChunkAt(minecraft.player.blockPosition())) return;
        var selected = minecraft.player.getMainHandItem();
        if (readyTicks < 359 && (!selected.is(Items.AMETHYST_SHARD) || !REACTING_SPYGLASS_MODEL.equals(selected.get(DataComponents.ITEM_MODEL)))) {
            if (waitLogTicks % 100 == 0) System.out.println("[scope-render-probe] waiting for selected reactive spyglass carrier and item model");
            return;
        }

        readyTicks++;
        if (readyTicks == START_USE_AT) {
            logState(minecraft, "before-use");
            minecraft.options.keyUse.setDown(true);
            minecraft.gameMode.useItem(minecraft.player, InteractionHand.MAIN_HAND);
            started = true;
            logState(minecraft, "use-requested");
        }
        if (readyTicks >= ACTIVE_CAPTURE_AT && !activeCaptureRequested && started) {
            activeCaptureRequested = true;
            logState(minecraft, "active-before-capture");
            for (var entity : minecraft.level.entitiesForRendering()) {
                if (entity instanceof net.minecraft.world.entity.Display.ItemDisplay display) {
                    var state = display.itemRenderState();
                    var stack = state == null ? net.minecraft.world.item.ItemStack.EMPTY : state.itemStack();
                    System.out.println("[scope-render-probe] display pos=" + display.position() + " glow=" + display.isCurrentlyGlowing()
                            + " color=" + display.getTeamColor() + " model=" + stack.get(DataComponents.ITEM_MODEL)
                            + " tint=" + stack.get(DataComponents.CUSTOM_MODEL_DATA)
                            + " transform=" + (display.renderState() == null ? null : display.renderState().transformation().get(1)));
                }
            }
            capture(minecraft, "scope-active.png", () -> activeCaptureComplete = true);
        }
        if (readyTicks == 145) {
            minecraft.options.keyUp.setDown(true);
            logState(minecraft, "movement-start");
        }
        if (readyTicks == 155) {
            minecraft.options.keyUp.setDown(false);
            logState(minecraft, "movement-end");
        }
        if (readyTicks == RELEASE_AT && started && minecraft.player.isUsingItem()) {
            minecraft.options.keyUse.setDown(false);
            minecraft.gameMode.releaseUsingItem(minecraft.player);
            logState(minecraft, "release-requested");
        }
        if (readyTicks >= IDLE_CAPTURE_AT && activeCaptureComplete && !idleCaptureRequested) {
            idleCaptureRequested = true;
            logState(minecraft, "idle-before-capture");
            capture(minecraft, "scope-idle.png", () -> idleCaptureComplete = true);
        }
        if (readyTicks == 200) {
            minecraft.player.getAbilities().flying = false;
            minecraft.player.onUpdateAbilities();
        }
        if (readyTicks == 220) {
            logState(minecraft, "ground-before-use");
            minecraft.options.keyUse.setDown(true);
            minecraft.gameMode.useItem(minecraft.player, InteractionHand.MAIN_HAND);
        }
        if (readyTicks == 280) {
            logState(minecraft, "ground-active");
            capture(minecraft, "scope-ground.png", () -> {});
        }
        if (readyTicks == 300) {
            minecraft.options.keyUse.setDown(false);
            minecraft.gameMode.releaseUsingItem(minecraft.player);
        }
        if (readyTicks == 340) logState(minecraft, "ground-restored");
        if (readyTicks == 360) {
            minecraft.player.getInventory().setSelectedSlot(1);
            minecraft.options.keyUse.setDown(true);
            minecraft.gameMode.useItem(minecraft.player, InteractionHand.MAIN_HAND);
        }
        if (readyTicks == 420) {
            logState(minecraft, "vanilla-overlay-reference");
            capture(minecraft, "scope-vanilla.png", () -> {});
        }
        if (readyTicks == 440) {
            minecraft.options.keyUse.setDown(false);
            minecraft.gameMode.releaseUsingItem(minecraft.player);
        }
        if (readyTicks >= STOP_AT && activeCaptureComplete && idleCaptureComplete) {
            stopped = true;
            System.out.println("[scope-render-probe] captures complete; stopping isolated client");
            minecraft.stop();
        }
    }

    private static void capture(Minecraft minecraft, String filename, Runnable complete) {
        Screenshot.grab(minecraft.gameDirectory, filename, minecraft.gameRenderer.mainRenderTarget(), 1,
                (Component result) -> {
                    System.out.println("[scope-render-probe] screenshot " + filename + ": " + result.getString());
                    complete.run();
                });
    }

    private static void logState(Minecraft minecraft, String phase) {
        System.out.println("[scope-render-probe] " + phase
                + " scoping=" + minecraft.player.isScoping()
                + " using=" + minecraft.player.isUsingItem()
                + " cameraFov=" + minecraft.gameRenderer.mainCamera().getFov()
                + " walkingSpeed=" + minecraft.player.getAbilities().getWalkingSpeed()
                + " flyingSpeed=" + minecraft.player.getAbilities().getFlyingSpeed()
                + " flying=" + minecraft.player.getAbilities().flying
                + " movementAttribute=" + minecraft.player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)
                + " position=" + minecraft.player.position()
                + " hand=" + minecraft.player.getMainHandItem());
    }
}
