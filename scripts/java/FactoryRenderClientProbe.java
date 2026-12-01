package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.object.equipment.ShieldModel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.util.RandomSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Client half of FactoryRenderFixture; captures staged visuals and exits without manual input. */
public final class FactoryRenderClientProbe implements ClientModInitializer {
    private static final Identifier FURNACE_SOUND = Identifier.fromNamespaceAndPath("govnoshevanie2", "steel_furnace");
    private final Map<String, Object> checks = new LinkedHashMap<>();
    private final List<SoundInstance> furnaceStarts = new ArrayList<>();
    private final List<Integer> furnaceStartTicks = new ArrayList<>();
    private final List<Long> furnaceStartNanos = new ArrayList<>();
    private final IdentityHashMap<SoundInstance, Boolean> seenSounds = new IdentityHashMap<>();
    private int ticks, phase, age, settled, readySeenTick = -1;
    private int firstFurnaceTick = -1, gapTicks, currentGapTicks, maxGapTicks;
    private int activeCheckTicks, stopRequestedTick = -1, soundStopConfirmedTick = -1;
    private boolean authenticated, done;
    private boolean decoratedShieldSeen;
    private boolean shieldUvChecked;
    private long creeperFadeStart = -1;
    private final boolean[] creeperFadeSamples = new boolean[4];
    private boolean soundListenerInstalled, soundStopRequested;
    private Path work;
    private final long started = System.currentTimeMillis();

    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }

    private void tick(Minecraft mc) {
        if (done) return;
        if (!soundListenerInstalled) {
            mc.getSoundManager().addListener((instance, weightedSounds, volume) -> onSound(instance));
            soundListenerInstalled = true;
        }
        if (++ticks > 1200) { finish(mc, "TIMEOUT"); return; }
        if (mc.player != null && mc.player.isDeadOrDying()) { mc.player.respawn(); return; }
        var server = mc.getCurrentServer();
        if (server != null) server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (mc.player == null || mc.level == null || mc.gui.screen() != null || mc.gui.overlay() != null) {
            settled = 0;
            return;
        }
        if (!authenticated) {
            mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
            mc.player.connection.sendCommand("login gv2-isolated-render");
            authenticated = true;
        }
        if (++settled < 30) return;
        if (work == null) work = mc.gameDirectory.toPath().getParent();
        mc.options.setCameraType(phase == 10 ? CameraType.THIRD_PERSON_FRONT : CameraType.FIRST_PERSON);
        mc.player.setYRot(0);
        mc.player.setXRot(phase == 10 ? 0 : 31);
        mc.player.setOldRot();
        age++;
        try {
            if (!shieldUvChecked) {
                checkShieldMeshUv(mc);
                shieldUvChecked = true;
            }
            if (phase == 0 && fresh(signal("a-ready"))) {
                if (readySeenTick < 0) readySeenTick = ticks;
                boolean sceneLoaded = mc.level.hasChunkAt(new BlockPos(0, 80, 4))
                        && mc.level.getBlockState(new BlockPos(0, 80, 4)).is(
                        BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("cyan_stained_glass")));
                if (ticks - readySeenTick < 30 || !expectedAt(mc, .5, 89, -10) || !sceneLoaded) {
                    tickSoundStop(mc);
                    return;
                }
                var models = inspectDisplays(mc, "circle_blue");
                require(mc.player.getInventory().getItem(1).get(DataComponents.DYED_COLOR).rgb() == 0x12ABCD
                                && mc.player.getInventory().getItem(2).get(DataComponents.DYED_COLOR).rgb() == 0xF09A31,
                        "vanilla client received independent RGB pencil tints for the shared model");
                requireModels(models, "crimson_ring", "crimson_charge", "explosion_laser");
                require(models.getOrDefault("laser_link_red", 0) >= 8,
                        "long relay beam did not deliver at least eight visible segments: " + models);
                requireBeamTint(mc, 0x0e345b);
                shot(mc, "factory-render-circle-blue.png");
                Files.writeString(signal("a-orange"), "orange");
                Files.writeString(signal("a-occlude"), "occlude");
                next();
            } else if (phase == 1 && fresh(signal("a-orange-ready")) && fresh(signal("a-occluded"))) {
                if (readySeenTick < 0) readySeenTick = ticks;
                if (ticks - readySeenTick < 30 || !expectedAt(mc, .5, 89, -10)) {
                    tickSoundStop(mc);
                    return;
                }
                require(mc.level.getBlockState(new BlockPos(0, 81, 4)).is(Blocks.STONE),
                        "occluding stone is present in the orange circle scene");
                var models = inspectDisplays(mc, "circle_orange_occluded");
                requireModels(models, "crimson_ring", "crimson_charge", "explosion_laser");
                requireBeamTint(mc, 0xff8000);
                shot(mc, "factory-render-circle-orange-occluded.png");
                if (Boolean.getBoolean("gv2.circleOnly")) {
                    Files.writeString(work.resolve("factory-render-fountain"), "ready");
                    phase = 20; readySeenTick = -1; return;
                }
                Files.writeString(signal("b-prepare"), "prepare");
                next();
            } else if (phase == 20 && fresh(work.resolve("factory-render-fountain-ready"))) {
                if (readySeenTick < 0) readySeenTick = ticks;
                if (ticks - readySeenTick < 9) return;
                shot(mc, "factory-render-circle-fountain.png");
                Files.writeString(signal("creeper-fade"), "start");
                phase = 21; age = 0; readySeenTick = -1;
            } else if (phase == 21) {
                Path fadeReady = signal("creeper-fade-ready");
                if (creeperFadeStart < 0 && fresh(fadeReady))
                    creeperFadeStart = Long.parseLong(Files.readString(fadeReady).trim());
                if (creeperFadeStart < 0) return;
                long elapsed = mc.level.getGameTime() - creeperFadeStart;
                if (elapsed < 0) return;
                int[] sampleTicks = {0, 2, 4, 6};
                String[] screenshots = {
                        "factory-render-creeper-ray-fade-0.png",
                        "factory-render-creeper-ray-fade-2.png",
                        "factory-render-creeper-ray-fade-4.png",
                        "factory-render-creeper-ray-fade-6.png"
                };
                for (int i = 0; i < sampleTicks.length; i++) {
                    if (creeperFadeSamples[i] || elapsed < sampleTicks[i]) continue;
                    if (elapsed > sampleTicks[i] + 1)
                        throw new AssertionError("missed creeper ray fade sample " + sampleTicks[i]
                                + "; current elapsed tick is " + elapsed);
                    require(mc.level.getBlockState(new BlockPos(0, 81, 4)).is(Blocks.STONE),
                            "stone occluder remains during creeper ray fade");
                    inspectCreeperFadeBeam(mc, elapsed, sampleTicks[i]);
                    shot(mc, screenshots[i]);
                    creeperFadeSamples[i] = true;
                    break;
                }
                if (creeperFadeSamples[3] && elapsed >= 8) finish(mc, "CAPTURED");
            } else if (phase == 2 && fresh(signal("b-ready"))) {
                if (readySeenTick < 0) readySeenTick = ticks;
                boolean sceneLoaded = mc.level.hasChunkAt(new BlockPos(0, 79, 3))
                        && mc.level.getBlockState(new BlockPos(0, 79, 3)).is(
                        BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("light_gray_concrete")));
                if (ticks - readySeenTick < 30 || !expectedAt(mc, .5, 89, -10) || !sceneLoaded) {
                    tickSoundStop(mc);
                    return;
                }
                var models = inspectDisplays(mc, "steel_block_models");
                requireModels(models, "steel_block", "steel_ingot", "unloading_frame_arrow");
                var equipment = inspectEquipment(mc);
                requireContains(equipment, "steel_helmet", "steel_chestplate", "steel_leggings", "steel_boots", "steel_sword", "steel_shield");
                if (!decoratedShieldSeen)
                    throw new AssertionError("missing blue patterned shield: " + checks.get("decorated_steel_shield"));
                shot(mc, "factory-render-steel-overview.png");
                Files.writeString(signal("c-prepare"), "prepare");
                next();
            } else if (phase == 3 && fresh(signal("c-ready"))) {
                if (readySeenTick < 0) readySeenTick = ticks;
                if (ticks - readySeenTick < 30 || !expectedAt(mc, .5, 82, -5)) {
                    tickSoundStop(mc);
                    return;
                }
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                var held = recordHeldItems(mc);
                requireContains(held, "steel_bow", "steel_fishing_rod", "steel_shield");
                mc.player.getInventory().setSelectedSlot(0);
                mc.options.keyUse.setDown(true);
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                next();
            } else if (phase == 4) {
                if (age == 10 || age == 20 || age == 35) {
                    boolean using = mc.player.isUsingItem();
                    checks.put("steel_bow_using_at_tick_" + age, using);
                    if (!using) throw new AssertionError("steel bow use ended before draw tick " + age);
                    shot(mc, "factory-render-steel-bow-draw-" + age + ".png");
                }
                if (age >= 35) {
                    mc.options.keyUse.setDown(false);
                    mc.gameMode.releaseUsingItem(mc.player);
                    next();
                }
            } else if (phase == 5 && age > 10) {
                mc.player.getInventory().setSelectedSlot(1);
                recordHeldItems(mc);
                next();
            } else if (phase == 6 && age > 10) {
                recordHeldItems(mc);
                requireContains(List.of(itemModel(mc.player.getMainHandItem())), "steel_fishing_rod");
                shot(mc, "factory-render-steel-rod-held.png");
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                next();
            } else if (phase == 7 && age > 10) {
                checks.put("steel_rod_bobber_visible", mc.player.fishing != null);
                if (mc.player.fishing == null) throw new AssertionError("steel rod bobber missing on client");
                shot(mc, "factory-render-steel-rod-cast.png");
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                mc.player.getInventory().setSelectedSlot(2);
                recordHeldItems(mc);
                next();
            } else if (phase == 8 && age > 10) {
                recordHeldItems(mc);
                requireContains(List.of(itemModel(mc.player.getMainHandItem())), "steel_shield");
                shot(mc, "factory-render-steel-shield-held.png");
                mc.options.keyUse.setDown(true);
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                next();
            } else if (phase == 9 && age > 10) {
                if (!mc.player.isUsingItem()) throw new AssertionError("steel shield is not blocking");
                if (!itemModel(mc.player.getUseItem()).contains("steel_shield"))
                    throw new AssertionError("blocking item is not the steel shield: " + mc.player.getUseItem());
                shot(mc, "factory-render-steel-shield-blocking.png");
                next();
            } else if (phase == 10 && age > 15) {
                shot(mc, "factory-render-steel-shield-third-person.png");
                mc.options.keyUse.setDown(false);
                mc.gameMode.releaseUsingItem(mc.player);
                next();
            }
            tickSoundStop(mc);
        } catch (Throwable throwable) {
            checks.put("error", throwable.toString());
            finish(mc, "FAIL");
        }
    }

    private void checkShieldMeshUv(Minecraft mc) throws IOException {
        Identifier meshId = Identifier.fromNamespaceAndPath("govnoshevanie2", "models/item/steel_shield_mesh.json");
        JsonObject model;
        try (var reader = mc.getResourceManager().openAsReader(meshId)) {
            model = JsonParser.parseReader(reader).getAsJsonObject();
        }
        var elements = model.getAsJsonArray("elements");
        if (elements.size() != 2) throw new AssertionError("custom shield must retain native plate and handle boxes");

        ModelPart nativeRoot = ShieldModel.createLayer().bakeRoot();
        checkShieldPieceUv(nativeRoot.getChild("plate").getRandomCube(RandomSource.create(0)),
                elements.get(0).getAsJsonObject().getAsJsonObject("faces"), "plate");
        checkShieldPieceUv(nativeRoot.getChild("handle").getRandomCube(RandomSource.create(0)),
                elements.get(1).getAsJsonObject().getAsJsonObject("faces"), "handle");
        checks.put("steel_shield_uv_matches_native_26_3", true);
    }

    private void inspectCreeperFadeBeam(Minecraft mc, long elapsed, int sample) {
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Display.ItemDisplay display) || !display.isCurrentlyGlowing()
                    || display.itemRenderState() == null) continue;
            ItemStack stack = display.itemRenderState().itemStack();
            var model = stack.get(DataComponents.ITEM_MODEL);
            var custom = stack.get(DataComponents.CUSTOM_MODEL_DATA);
            if (model != null && model.getPath().equals("creeper_attack_laser") && custom != null
                    && custom.colors().contains(0xff8e32)) {
                checks.put("creeper_ray_fade_sample_" + sample, Map.of(
                        "elapsed_game_ticks", elapsed,
                        "glowing", display.isCurrentlyGlowing(),
                        "tint", custom.colors()));
                return;
            }
        }
        throw new AssertionError("missing glowing orange creeper ray at fade sample " + sample);
    }

    private void checkShieldPieceUv(ModelPart.Cube nativeCube, JsonObject modelFaces, String piece) {
        for (ModelPart.Polygon polygon : nativeCube.polygons) {
            String face = shieldFace(polygon.normal().x(), polygon.normal().y(), polygon.normal().z());
            JsonArray uv = modelFaces.getAsJsonObject(face).getAsJsonArray("uv");
            float minU = Float.POSITIVE_INFINITY, minV = Float.POSITIVE_INFINITY;
            float maxU = Float.NEGATIVE_INFINITY, maxV = Float.NEGATIVE_INFINITY;
            for (ModelPart.Vertex vertex : polygon.vertices()) {
                float u = vertex.u() * 64.0f / 4.0f;
                float v = vertex.v() * 64.0f / 4.0f;
                minU = Math.min(minU, u); maxU = Math.max(maxU, u);
                minV = Math.min(minV, v); maxV = Math.max(maxV, v);
            }
            float jsonMinU = Math.min(uv.get(0).getAsFloat(), uv.get(2).getAsFloat());
            float jsonMaxU = Math.max(uv.get(0).getAsFloat(), uv.get(2).getAsFloat());
            float jsonMinV = Math.min(uv.get(1).getAsFloat(), uv.get(3).getAsFloat());
            float jsonMaxV = Math.max(uv.get(1).getAsFloat(), uv.get(3).getAsFloat());
            if (Math.abs(minU - jsonMinU) > 1.0E-4 || Math.abs(maxU - jsonMaxU) > 1.0E-4
                    || Math.abs(minV - jsonMinV) > 1.0E-4 || Math.abs(maxV - jsonMaxV) > 1.0E-4) {
                throw new AssertionError("steel shield " + piece + " " + face + " UV differs from native ShieldModel: "
                        + java.util.Arrays.toString(new float[]{jsonMinU, jsonMinV, jsonMaxU, jsonMaxV})
                        + " vs " + java.util.Arrays.toString(new float[]{minU, minV, maxU, maxV}));
            }
        }
    }

    private static String shieldFace(float x, float y, float z) {
        if (Math.abs(x) > .5f) return x < 0 ? "west" : "east";
        if (Math.abs(y) > .5f) return y < 0 ? "down" : "up";
        return z < 0 ? "north" : "south";
    }

    private void onSound(SoundInstance instance) {
        if (!FURNACE_SOUND.equals(instance.getIdentifier()) || seenSounds.put(instance, Boolean.TRUE) != null) return;
        furnaceStarts.add(instance);
        furnaceStartTicks.add(ticks);
        furnaceStartNanos.add(System.nanoTime());
        if (firstFurnaceTick < 0) firstFurnaceTick = ticks;
    }

    private int activeFurnaceSounds(Minecraft mc) {
        int active = 0;
        for (var instance : furnaceStarts) if (mc.getSoundManager().isActive(instance)) active++;
        return active;
    }

    private void tickSoundStop(Minecraft mc) throws Exception {
        if (firstFurnaceTick < 0) return;
        int elapsed = ticks - firstFurnaceTick;
        int active = -1;
        if (elapsed >= 5 && !soundStopRequested) {
            active = activeFurnaceSounds(mc);
            activeCheckTicks++;
            if (active == 0) { gapTicks++; maxGapTicks = Math.max(maxGapTicks, ++currentGapTicks); }
            else currentGapTicks = 0;
        }
        if (phase < 11) return;
        if (!soundStopRequested && elapsed >= 260) {
            writeSoundMetrics();
            Files.writeString(signal("sound-stop"), "stop");
            soundStopRequested = true;
            stopRequestedTick = ticks;
            return;
        }
        if (!soundStopRequested || ticks <= stopRequestedTick) return;
        active = activeFurnaceSounds(mc);
        checks.put("steel_furnace_active_after_stop", active);
        if (active == 0) {
            soundStopConfirmedTick = ticks;
            checks.put("steel_furnace_stop_confirmed_tick", soundStopConfirmedTick);
            checks.put("steel_furnace_stop_latency_ticks", stopRequestedTick < 0 ? -1 : ticks - stopRequestedTick);
            finish(mc, furnaceStarts.size() >= 3 ? "CAPTURED" : "FAIL_SOUND_STARTS");
        } else if (ticks >= stopRequestedTick + 5) {
            checks.put("steel_furnace_stop_confirmed_tick", -1);
            finish(mc, "FAIL_SOUND_STOP_TIMEOUT");
        }
    }

    private void writeSoundMetrics() {
        var intervals = new ArrayList<Integer>();
        for (int i = 1; i < furnaceStartTicks.size(); i++)
            intervals.add(furnaceStartTicks.get(i) - furnaceStartTicks.get(i - 1));
        checks.put("steel_furnace_start_ticks", furnaceStartTicks);
        checks.put("steel_furnace_start_intervals_ticks", intervals);
        checks.put("steel_furnace_start_system_nanos", furnaceStartNanos);
        checks.put("steel_furnace_starts_after_first", furnaceStarts.size());
        checks.put("steel_furnace_active_check_ticks", activeCheckTicks);
        checks.put("steel_furnace_gap_ticks", gapTicks);
        checks.put("steel_furnace_max_gap_ticks", maxGapTicks);
        checks.put("steel_furnace_stop_requested_tick", ticks);
        checks.put("steel_furnace_elapsed_since_first_ticks", ticks - firstFurnaceTick);
    }

    private boolean fresh(Path path) {
        try { return Files.getLastModifiedTime(path).toMillis() >= started; }
        catch (java.io.IOException missing) { return false; }
    }

    private Path signal(String name) { return work.resolve("factory-render-" + name); }
    private void next() { phase++; age = 0; readySeenTick = -1; }
    private boolean expectedAt(Minecraft mc, double x, double y, double z) {
        return mc.player.position().distanceToSqr(x, y, z) < .25;
    }
    private Map<String, Integer> inspectDisplays(Minecraft mc, String key) {
        Map<String, Integer> models = new LinkedHashMap<>();
        var positions = new ArrayList<String>();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Display.ItemDisplay display) || display.itemRenderState() == null) continue;
            var itemModel = display.itemRenderState().itemStack().get(DataComponents.ITEM_MODEL);
            if (itemModel == null) continue;
            String path = itemModel.getPath();
            models.merge(path, 1, Integer::sum);
            positions.add(path + "@" + display.position() + ":dist=" + display.distanceToSqr(mc.player));
        }
        checks.put(key, models);
        checks.put(key + "_display_positions", positions);
        return models;
    }

    private List<String> inspectEquipment(Minecraft mc) {
        List<String> equipmentModels = new ArrayList<>();
        decoratedShieldSeen = false;
        for (var entity : mc.level.entitiesForRendering()) if (entity instanceof LivingEntity living) {
            for (var slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                    EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND)) {
                var stack = living.getItemBySlot(slot);
                String model = itemModel(stack);
                if (model.contains("steel_")) {
                    equipmentModels.add(slot.name() + ":" + model);
                    if (model.contains("steel_shield")) {
                        var base = stack.get(DataComponents.BASE_COLOR);
                        var patterns = stack.get(DataComponents.BANNER_PATTERNS);
                        checks.put("decorated_steel_shield", List.of(String.valueOf(base), String.valueOf(patterns)));
                        decoratedShieldSeen |= base == DyeColor.BLUE && patterns != null
                                && !patterns.equals(BannerPatternLayers.EMPTY);
                    }
                }
            }
        }
        checks.put("steel_equipment_models", equipmentModels);
        return equipmentModels;
    }

    private List<String> recordHeldItems(Minecraft mc) {
        var held = new ArrayList<String>();
        for (int slot = 0; slot < 3; slot++) held.add(slot + ":" + itemModel(mc.player.getInventory().getItem(slot)));
        checks.put("steel_held_item_models", held);
        checks.put("selected_held_item_model", itemModel(mc.player.getMainHandItem()));
        return held;
    }

    private void requireModels(Map<String, Integer> models, String... required) {
        for (var model : required) if (!models.containsKey(model))
            throw new AssertionError("missing rendered item model: " + model + " among " + models.keySet());
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    private void requireContains(List<String> models, String... required) {
        for (var model : required) if (models.stream().noneMatch(value -> value.contains(model)))
            throw new AssertionError("missing item model: " + model + " among " + models);
    }

    private void requireBeamTint(Minecraft mc, int expected) {
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Display.ItemDisplay display) || display.itemRenderState() == null) continue;
            var stack = display.itemRenderState().itemStack();
            var model = stack.get(DataComponents.ITEM_MODEL);
            var custom = stack.get(DataComponents.CUSTOM_MODEL_DATA);
            if (model != null && model.getPath().equals("explosion_laser") && custom != null
                    && custom.colors().contains(expected)) {
                checks.put("explosion_laser_tint_" + Integer.toHexString(expected), custom.colors());
                return;
            }
        }
        throw new AssertionError("explosion_laser missing custom tint #" + Integer.toHexString(expected));
    }

    private String itemModel(ItemStack stack) {
        var model = stack.get(DataComponents.ITEM_MODEL);
        return model == null ? "<none>" : model.toString();
    }

    private void shot(Minecraft mc, String name) {
        var camera = mc.gameRenderer.mainCamera();
        var view = new LinkedHashMap<String, Object>();
        view.put("player_position", mc.player.position().toString());
        view.put("player_eye", mc.player.getEyePosition().toString());
        view.put("player_yaw", mc.player.getYRot());
        view.put("player_pitch", mc.player.getXRot());
        view.put("camera_initialized", camera.isInitialized());
        view.put("camera_position", camera.position().toString());
        view.put("camera_yaw", camera.yRot());
        view.put("camera_pitch", camera.xRot());
        view.put("camera_forward", camera.forwardVector().toString());
        view.put("camera_entity", camera.entity() == null ? "<none>" : camera.entity().getClass().getName());
        view.put("camera_entity_position", camera.entity() == null ? "<none>" : camera.entity().position().toString());
        view.put("camera_type", mc.options.getCameraType().toString());
        checks.put("view_" + name, view);
        Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, callback -> {});
    }

    private void finish(Minecraft mc, String status) {
        if (done) return;
        done = true;
        checks.put("status", status);
        checks.put("phase", phase);
        checks.put("ticks", ticks);
        try {
            Files.writeString(mc.gameDirectory.toPath().resolve("factory-render-client.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(checks));
        } catch (Exception exception) { exception.printStackTrace(); }
        mc.stop();
    }
}
