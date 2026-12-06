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
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Real-client regression probe for the tracked resonant creeper presentation and warning spheres. */
public final class ResonantCreeperClientProbe implements ClientModInitializer {
    private static final Identifier[] PART_MODELS = {
            id("resonant_creeper_head"), id("resonant_creeper_body"),
            id("resonant_creeper_right_hind_leg"), id("resonant_creeper_left_hind_leg"),
            id("resonant_creeper_right_front_leg"), id("resonant_creeper_left_front_leg")
    };
    private static final Identifier WARNING_MODEL = id("warning_sphere");
    private static final int MAX_TICKS = 1500;
    private static final int REQUIRED_OBSERVATION_TICKS = 300;
    private final JsonArray samples = new JsonArray();
    private int ticks, observedTicks, maxPartCount, warningCount;
    private boolean nativeSeen, sixPartsSeen, movedEnough, partsFollow, legAnimation;
    private boolean warningScaleSeen, movingScreenshotDone, sphereScreenshotDone, stopped;
    private boolean deathTiltSeen, deathCleanupSeen, deathScreenshotDone;
    private boolean hurtOverlaySeen,hurtOverlayCleared;private int hurtFrames;
    private Vec3 initialMobPosition, lastMobPosition;
    private double maxMobTravel, maxPartOffset, maxWarningScale, minWarningScale = Double.POSITIVE_INFINITY;
    private float firstLegRotation, lastLegRotation;
    private int nativeId = -1;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[creeper-client] waiting for resonant creeper fixture");
    }

    private void tick(Minecraft minecraft) {
        if (stopped) return;
        if (++ticks > MAX_TICKS) { finish(minecraft, false, "timeout"); return; }
        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (minecraft.player == null || minecraft.level == null) return;
        if (minecraft.player.isDeadOrDying()) {
            minecraft.player.respawn(); return;
        }

        Creeper creeper = null;
        List<Display.ItemDisplay> parts = new ArrayList<>(6);
        List<Display.ItemDisplay> warnings = new ArrayList<>();
        for (var entity : minecraft.level.entitiesForRendering()) {
            if (entity instanceof Creeper candidate && !candidate.isRemoved()
                    && (nativeId == candidate.getId() || nativeId < 0 && Math.abs(candidate.getY()-281)<2
                    && candidate.position().distanceToSqr(new Vec3(-600.5,281,480.5))<1600)) creeper = candidate;
            if (!(entity instanceof Display.ItemDisplay display)) continue;
            if (Math.abs(display.getY()-281)>8 || display.position().distanceToSqr(new Vec3(-600.5,281,480.5))>10000) continue;
            var state = display.itemRenderState();
            if (state == null || state.itemStack() == null) continue;
            Identifier model = state.itemStack().get(DataComponents.ITEM_MODEL);
            if (model == null) continue;
            for (Identifier expected : PART_MODELS) if (expected.equals(model)) parts.add(display);
            if (WARNING_MODEL.equals(model)) warnings.add(display);
        }
        maxPartCount = Math.max(maxPartCount, parts.size());
        warningCount = Math.max(warningCount, warnings.size());
        if(parts.size()==6){
            boolean allHurt=parts.stream().allMatch(part->{
                var data=part.itemRenderState().itemStack().get(DataComponents.CUSTOM_MODEL_DATA);
                return data!=null&&Boolean.TRUE.equals(data.getBoolean(0));
            });
            if(allHurt&&creeper!=null&&creeper.deathTime==0){
                hurtOverlaySeen=true;
                if(++hurtFrames==3)capture(minecraft,"creeper-hurt.png");
            }else if(hurtOverlaySeen&&creeper!=null&&creeper.deathTime==0)hurtOverlayCleared=true;
        }
        if (creeper != null) {
            nativeId = creeper.getId();
            nativeSeen = true;
            Vec3 position = creeper.position();
            if (initialMobPosition == null) initialMobPosition = position;
            lastMobPosition = position;
            maxMobTravel = Math.max(maxMobTravel, position.distanceTo(initialMobPosition));
            movedEnough |= maxMobTravel >= 3.0;
            sixPartsSeen |= parts.size() == 6;
            if (creeper.deathTime > 0 && parts.size() == 6) {
                for (var part : parts) {
                    Identifier model = part.itemRenderState().itemStack().get(DataComponents.ITEM_MODEL);
                    if (model == null || !model.getPath().endsWith("_body")) continue;
                    var state = part.renderState();
                    if (state == null) continue;
                    float z = state.transformation().get(part.calculateInterpolationProgress(1.0F))
                            .leftRotation().z();
                    if (Math.abs(z) >= 0.10F) {
                        deathTiltSeen = true;
                        if (!deathScreenshotDone) {
                            deathScreenshotDone = true;
                            capture(minecraft, "creeper-death.png");
                        }
                    }
                }
            }
            if (parts.size() == 6) {
                double farthest = 0;
                for (var part : parts) farthest = Math.max(farthest, part.position().distanceTo(position));
                maxPartOffset = Math.max(maxPartOffset, farthest);
                partsFollow |= farthest <= 1.8;
                var leg = parts.stream().filter(part -> part.itemRenderState().itemStack().get(DataComponents.ITEM_MODEL)
                        .getPath().endsWith("_leg")).findFirst().orElseThrow();
                var legState = leg.renderState();
                if (legState != null) {
                    float angle = legState.transformation().get(leg.calculateInterpolationProgress(1.0F))
                            .leftRotation().angle();
                    if (observedTicks == 0) firstLegRotation = angle;
                    lastLegRotation = angle;
                    legAnimation |= Math.abs(angle - firstLegRotation) > 0.08F;
                }
            }
            if (!movingScreenshotDone && observedTicks >= 30 && movedEnough && parts.size() == 6
                    && Math.abs(minecraft.player.getY()-281)<2) {
                movingScreenshotDone = true;
                capture(minecraft, "creeper-moving.png");
            }
            if (samples.size() < 30 && (observedTicks <= 30 || observedTicks % 20 == 0)) {
                JsonObject sample = new JsonObject(); sample.addProperty("tick", ticks);
                sample.add("mob", vectorJson(position)); sample.addProperty("parts", parts.size());
                sample.addProperty("farthest_part_offset", parts.size() == 6 ? farthestOffset(parts, position) : -1);
                sample.addProperty("warning_spheres", warnings.size());
                samples.add(sample);
            }
        }
        if (nativeSeen) observedTicks++;
        if (deathTiltSeen && creeper == null && parts.isEmpty()) deathCleanupSeen = true;
        for (var warning : warnings) {
            var render = warning.renderState();
            if (render == null) continue;
            var transform = render.transformation().get(warning.calculateInterpolationProgress(1.0F));
            float scale = Math.max(transform.scale().x(), Math.max(transform.scale().y(), transform.scale().z()));
            maxWarningScale = Math.max(maxWarningScale, scale);
            minWarningScale = Math.min(minWarningScale, scale);
            warningScaleSeen |= scale >= 3.8F && scale <= 4.2F;
        }
        if (!sphereScreenshotDone && warningScaleSeen) {
            sphereScreenshotDone = true;
            capture(minecraft, "creeper-spheres.png");
        }
        if (nativeSeen && observedTicks >= REQUIRED_OBSERVATION_TICKS && deathCleanupSeen) {
            finish(minecraft, allChecksPass(), "observations_complete");
        }
    }

    private double farthestOffset(List<Display.ItemDisplay> parts, Vec3 position) {
        double farthest = 0;
        for (var part : parts) farthest = Math.max(farthest, part.position().distanceTo(position));
        return farthest;
    }

    private boolean allChecksPass() {
        return nativeSeen && sixPartsSeen && maxPartCount == 6 && movedEnough && partsFollow && legAnimation
                && warningScaleSeen && minWarningScale <= 0.1 && movingScreenshotDone && sphereScreenshotDone
                && maxMobTravel >= 3.0 && maxPartOffset <= 1.8 && deathTiltSeen && deathCleanupSeen
                && observedTicks >= REQUIRED_OBSERVATION_TICKS && hurtOverlaySeen && hurtOverlayCleared;
    }

    private void capture(Minecraft minecraft, String filename) {
        Screenshot.grab(minecraft.gameDirectory, filename, minecraft.gameRenderer.mainRenderTarget(), 1,
                (Component result) -> minecraft.execute(() ->
                        System.out.println("[creeper-client] screenshot " + filename + ": " + result.getString())));
    }

    private void finish(Minecraft minecraft, boolean passed, String reason) {
        if (stopped) return;
        stopped = true;
        JsonObject result = new JsonObject();
        result.addProperty("passed", passed); result.addProperty("reason", reason);
        result.addProperty("hurt_overlay_seen_on_all_body_parts",hurtOverlaySeen);
        result.addProperty("hurt_overlay_clears_after_native_hurt_timer",hurtOverlayCleared);
        result.addProperty("client_ticks", ticks); result.addProperty("observed_ticks_after_first_creeper", observedTicks);
        result.addProperty("native_creeper_seen", nativeSeen); result.addProperty("exactly_six_parts_seen", sixPartsSeen && maxPartCount == 6);
        result.addProperty("part_count_max", maxPartCount); result.addProperty("mob_moved_at_least_3_blocks", movedEnough);
        result.addProperty("max_mob_travel", maxMobTravel); result.addProperty("parts_follow_native_mob", partsFollow);
        result.addProperty("max_part_offset", maxPartOffset); result.addProperty("leg_rotation_animation_seen", legAnimation);
        result.addProperty("warning_sphere_count_max", warningCount); result.addProperty("warning_scale_0_to_4_seen", warningScaleSeen);
        result.addProperty("max_warning_scale", maxWarningScale);
        result.addProperty("death_tilt_seen_on_six_parts", deathTiltSeen);
        result.addProperty("death_attachment_cleanup_seen", deathCleanupSeen);
        result.addProperty("min_warning_scale", Double.isFinite(minWarningScale) ? minWarningScale : -1);
        result.addProperty("moving_screenshot", "creeper-moving.png");
        result.addProperty("sphere_screenshot", "creeper-spheres.png");
        result.addProperty("death_screenshot", "creeper-death.png");
        if (initialMobPosition != null) result.add("initial_mob_position", vectorJson(initialMobPosition));
        if (lastMobPosition != null) result.add("last_mob_position", vectorJson(lastMobPosition));
        result.addProperty("first_leg_rotation", firstLegRotation); result.addProperty("last_leg_rotation", lastLegRotation);
        result.add("samples", samples);
        System.out.println("GV2_CREEPER_CLIENT " + result);
        try {
            Files.writeString(minecraft.gameDirectory.toPath().resolve("creeper-client-result.json"), result.toString());
        } catch (Exception failure) { failure.printStackTrace(); }
        minecraft.stop();
    }

    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath("govnoshevanie2", path); }
    private static JsonObject vectorJson(Vec3 value) {
        JsonObject json = new JsonObject(); json.addProperty("x", value.x); json.addProperty("y", value.y); json.addProperty("z", value.z); return json;
    }
}
