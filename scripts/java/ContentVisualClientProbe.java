package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.client.resources.sounds.SoundInstance;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Client-side visual and loop-stop probe for the crimson telegraph and cartographic scanner. */
public final class ContentVisualClientProbe implements ClientModInitializer {
    private static final Identifier HEAD_MODEL = id("crimson_skeleton_head");
    private static final Identifier RING_MODEL = id("crimson_ring");
    private static final Identifier CHARGE_MODEL = id("crimson_charge");
    private static final Identifier FLASH_MODEL = id("crimson_flash");
    private static final Identifier LOOP_SOUND = id("cartographer_loop");
    private static final ResourceKey<net.minecraft.world.item.equipment.EquipmentAsset> CRIMSON_ASSET =
            ResourceKey.create(EquipmentAssets.ROOT_ID, id("crimson_wither_skeleton"));
    private static final int MAX_TICKS = 1400;
    private static final int SETTLED_TICKS = 30;
    private static final double FIXTURE_X = 8.0, FIXTURE_Y = 80.0, FIXTURE_Z = 8.0;
    private final List<SoundInstance> sounds = new ArrayList<>();
    private final List<Integer> soundStarts = new ArrayList<>();
    private final List<JsonObject> audioGaps = new ArrayList<>();
    private final Map<SoundInstance, Boolean> seenSounds = new IdentityHashMap<>();
    private int ticks, settledTicks, maxRingCount, maxChargeCount;
    private int firstLoopTick = -1, thirdStartTick = -1, flagTick = -1, idleSince = -1;
    private int gapStart = -1, stopWaitTicks = -1;
    private boolean listenerInstalled, crimsonSeen, headModelSeen, chestAssetSeen;
    private boolean flashSeen, mainScreenshotRequested, flashScreenshotRequested;
    private boolean stopFlagWritten, stoppedByFlag, idleAfterStop, stopped;
    private boolean cameraPositionCorrect, cameraRotationSet;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[content-visual-client] waiting for scanner and crimson fixtures");
    }

    private void tick(Minecraft minecraft) {
        if (stopped) return;
        if (!listenerInstalled) {
            minecraft.getSoundManager().addListener((instance, weightedSounds, volume) -> onSound(instance));
            listenerInstalled = true;
        }
        if (++ticks > MAX_TICKS) { finish(minecraft, "timeout"); return; }
        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (minecraft.player == null || minecraft.level == null) { settledTicks = 0; return; }
        if (minecraft.player.isDeadOrDying()) { minecraft.player.respawn(); settledTicks = 0; return; }
        if (minecraft.gui.screen() != null || minecraft.gui.overlay() != null) { settledTicks = 0; return; }
        if (++settledTicks < SETTLED_TICKS) return;

        inspectCrimson(minecraft);
        inspectDisplays(minecraft);
        observeAudio(minecraft);
        if (!stopFlagWritten && thirdStartTick >= 0 && ticks >= thirdStartTick + 30) writeStopFlag();
        minecraft.player.setYRot(0.0F);
        minecraft.player.setXRot(5.0F);
        cameraRotationSet = true;
        var p = minecraft.player.position();
        cameraPositionCorrect = p.distanceToSqr(FIXTURE_X + 0.5, FIXTURE_Y, FIXTURE_Z - 7.5) <= 0.36;

        if (!mainScreenshotRequested && crimsonSeen && maxRingCount > 0 && maxChargeCount > 0) {
            mainScreenshotRequested = true;
            capture(minecraft, "content-visual-crimson.png");
        }
        if (!flashScreenshotRequested && flashSeen) {
            flashScreenshotRequested = true;
            capture(minecraft, "content-visual-flash.png");
        }
        if (stopFlagWritten && flagTick >= 0) {
            int active = activeSoundCount(minecraft);
            if (active == 0) {
                if (idleSince < 0) {
                    idleSince = ticks;
                    stopWaitTicks = ticks - flagTick;
                    stoppedByFlag = stopWaitTicks <= 10 && ticks - soundStarts.get(soundStarts.size() - 1) < 202;
                }
                idleAfterStop = ticks - idleSince >= 30;
            } else {
                idleSince = -1;
                if (ticks - flagTick > 10) stopWaitTicks = ticks - flagTick;
            }
            if (idleAfterStop && mainScreenshotRequested) finish(minecraft, "completed");
        }
    }

    private void inspectCrimson(Minecraft minecraft) {
        WitherSkeleton closest = null;
        double distance = 100.0;
        for (var entity : minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof WitherSkeleton skeleton) || skeleton.isRemoved()) continue;
            double d = skeleton.position().distanceToSqr(FIXTURE_X, FIXTURE_Y, FIXTURE_Z);
            if (d < distance) { closest = skeleton; distance = d; }
        }
        if (closest == null) return;
        crimsonSeen = true;
        var head = closest.getItemBySlot(EquipmentSlot.HEAD);
        headModelSeen |= HEAD_MODEL.equals(head.get(DataComponents.ITEM_MODEL));
        var chest = closest.getItemBySlot(EquipmentSlot.CHEST);
        Equippable equippable = chest.get(DataComponents.EQUIPPABLE);
        chestAssetSeen |= equippable != null && equippable.assetId().filter(CRIMSON_ASSET::equals).isPresent();
    }

    private void inspectDisplays(Minecraft minecraft) {
        int rings = 0, charges = 0;
        for (var entity : minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof Display.ItemDisplay display) || display.isRemoved()) continue;
            if (display.position().distanceToSqr(FIXTURE_X, FIXTURE_Y, FIXTURE_Z) > 1600) continue;
            var state = display.itemRenderState();
            if (state == null || state.itemStack() == null) continue;
            Identifier model = state.itemStack().get(DataComponents.ITEM_MODEL);
            if (RING_MODEL.equals(model)) rings++;
            if (CHARGE_MODEL.equals(model)) charges++;
            if (FLASH_MODEL.equals(model)) flashSeen = true;
        }
        maxRingCount = Math.max(maxRingCount, rings);
        maxChargeCount = Math.max(maxChargeCount, charges);
    }

    private void onSound(SoundInstance instance) {
        if (!LOOP_SOUND.equals(instance.getIdentifier()) || seenSounds.put(instance, Boolean.TRUE) != null) return;
        soundStarts.add(ticks);
        sounds.add(instance);
        if (firstLoopTick < 0) firstLoopTick = ticks;
        if (soundStarts.size() == 3) thirdStartTick = ticks;
    }

    private void writeStopFlag() {
        try {
            flagTick = ticks;
            Files.writeString(Minecraft.getInstance().gameDirectory.toPath().resolve("content-stop-scanner.flag"),
                    "stop scanner loop probe");
            stopFlagWritten = true;
        } catch (Exception failure) { failure.printStackTrace(); }
    }

    private void observeAudio(Minecraft minecraft) {
        if (firstLoopTick < 0 || stopFlagWritten) return;
        int active = activeSoundCount(minecraft);
        if (active == 0 && gapStart < 0) gapStart = ticks;
        if (active > 0 && gapStart >= 0) {
            if (audioGaps.size() < 40) {
                JsonObject gap = new JsonObject();
                gap.addProperty("start_tick", gapStart);
                gap.addProperty("end_tick", ticks - 1);
                gap.addProperty("length_ticks", ticks - gapStart);
                audioGaps.add(gap);
            }
            gapStart = -1;
        }
    }

    private int activeSoundCount(Minecraft minecraft) {
        int active = 0;
        for (SoundInstance instance : sounds) if (minecraft.getSoundManager().isActive(instance)) active++;
        return active;
    }

    private void capture(Minecraft minecraft, String filename) {
        Screenshot.grab(minecraft.gameDirectory, filename, minecraft.gameRenderer.mainRenderTarget(), 1,
                (Component result) -> minecraft.execute(() ->
                        System.out.println("[content-visual-client] screenshot " + filename + ": " + result.getString())));
    }

    private void finish(Minecraft minecraft, String reason) {
        if (stopped) return;
        stopped = true;
        JsonObject result = new JsonObject();
        result.addProperty("reason", reason);
        result.addProperty("client_ticks", ticks);
        result.addProperty("settled_ticks", settledTicks);
        result.addProperty("native_crimson_wither_skeleton_seen", crimsonSeen);
        result.addProperty("head_item_model_correct", headModelSeen);
        result.addProperty("chest_equipment_asset_correct", chestAssetSeen);
        result.addProperty("ring_display_count_max", maxRingCount);
        result.addProperty("charge_display_count_max", maxChargeCount);
        result.addProperty("flash_display_seen", flashSeen);
        result.addProperty("main_screenshot_requested", mainScreenshotRequested);
        result.addProperty("flash_screenshot_requested", flashScreenshotRequested);
        result.addProperty("camera_position_correct", cameraPositionCorrect);
        result.addProperty("camera_rotation_set", cameraRotationSet);
        result.addProperty("first_loop_tick", firstLoopTick);
        result.addProperty("loop_start_count", soundStarts.size());
        JsonArray starts = new JsonArray();
        JsonArray intervals = new JsonArray();
        for (int value : soundStarts) starts.add(value);
        for (int i = 1; i < soundStarts.size(); i++) intervals.add(soundStarts.get(i) - soundStarts.get(i - 1));
        result.add("loop_start_ticks", starts);
        result.add("loop_start_intervals_ticks", intervals);
        result.add("audio_gaps", new com.google.gson.Gson().toJsonTree(audioGaps));
        result.addProperty("stop_flag_written", stopFlagWritten);
        result.addProperty("third_start_tick", thirdStartTick);
        result.addProperty("stop_flag_tick", flagTick);
        result.addProperty("stopped_within_10_ticks_before_natural_eof", stoppedByFlag);
        result.addProperty("idle_30_ticks_after_stop", idleAfterStop);
        result.addProperty("stop_wait_ticks_max", stopWaitTicks);
        result.addProperty("main_screenshot", "screenshots/content-visual-crimson.png");
        result.addProperty("flash_screenshot", "screenshots/content-visual-flash.png");
        try {
            Files.writeString(minecraft.gameDirectory.toPath().resolve("content-visual-client.json"), result.toString());
        } catch (Exception failure) { failure.printStackTrace(); }
        System.out.println("GV2_CONTENT_VISUAL_CLIENT " + result);
        minecraft.stop();
    }

    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath("govnoshevanie2", path); }
}
