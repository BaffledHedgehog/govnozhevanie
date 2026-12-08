package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.equipment.Equippable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Captures the crimson skeleton with bare, iron, and diamond gear using a real vanilla client. */
public final class CrimsonArmorClient implements ClientModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.bloomWork"));
    private final List<Map<String, Object>> stages = new ArrayList<>();
    private int ticks, authAge, stageAge, stage = -1, capturedStage = -1, entityId;
    private boolean auth, requested, done;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft mc) {
        try {
            if (done) return;
            if (++ticks > 1200) throw new AssertionError("Crimson armor client timed out");
            if (mc.getCurrentServer() != null)
                mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
            if (mc.player == null || mc.level == null || mc.gui.screen() != null || mc.gui.overlay() != null) return;
            if (!auth) {
                mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
                mc.player.connection.sendCommand("login gv2-isolated-render");
                auth = true;
                return;
            }
            if (++authAge < 50 || !Files.exists(work.resolve("scene-ready.txt"))) return;
            if (!requested) {
                entityId = Integer.parseInt(Files.readString(work.resolve("scene-ready.txt")).trim());
                mc.player.setYRot(0);
                mc.player.setXRot(0);
                mc.player.setOldRot();
                Files.writeString(work.resolve("request.txt"), "0");
                requested = true;
                return;
            }
            Path activeFile = work.resolve("stage-active.json");
            if (!Files.exists(activeFile)) return;
            JsonObject active = JsonParser.parseString(Files.readString(activeFile)).getAsJsonObject();
            int activeStage = active.get("stage").getAsInt();
            if (activeStage != stage) {
                if (activeStage != stage + 1) return;
                stage = activeStage;
                stageAge = 0;
            }
            if (stage == capturedStage) return;
            if (++stageAge < 15) return;
            Entity found = mc.level.getEntity(entityId);
            if (!(found instanceof LivingEntity entity)) throw new AssertionError("Crimson entity missing from client world");
            Map<String, Object> report = inspect(entity);
            String[] labels = {"bare", "iron", "diamond", "side"};
            String label = labels[stage];
            Screenshot.grab(mc.gameDirectory, "crimson-armor-" + label + ".png",
                    mc.gameRenderer.mainRenderTarget(), 1, ignored -> {});
            report.put("stage", label);
            report.put("entity_id", entityId);
            stages.add(report);
            capturedStage = stage;
            if (stage == 3) finish(mc, null);
            else Files.writeString(work.resolve("request.txt"), Integer.toString(stage + 1));
        } catch (Throwable failure) {
            finish(mc, failure.toString());
        }
    }

    private Map<String, Object> inspect(LivingEntity entity) {
        var result = new LinkedHashMap<String, Object>();
        result.put("type", net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
        for (EquipmentSlot slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
            var stack = entity.getItemBySlot(slot);
            var model = stack.get(DataComponents.ITEM_MODEL);
            Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
            result.put(slot.getName() + "_item", net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getKey(stack.getItem()).toString());
            result.put(slot.getName() + "_item_model", model == null ? "" : model.toString());
            result.put(slot.getName() + "_equipment_asset", equippable == null ? ""
                    : equippable.assetId().map(key -> key.identifier().toString()).orElse(""));
        }
        var head = entity.getItemBySlot(EquipmentSlot.HEAD);
        var chest = entity.getItemBySlot(EquipmentSlot.CHEST);
        if (stage == 0) {
            require("govnoshevanie2:crimson_skeleton_head".equals(String.valueOf(head.get(DataComponents.ITEM_MODEL))),
                    "bare crimson head model was not received");
            require("govnoshevanie2:crimson_wither_skeleton".equals(chest.get(DataComponents.EQUIPPABLE)
                    .assetId().map(key -> key.identifier().toString()).orElse("")), "bare crimson chest model was not received");
        } else {
            String material = stage == 1 ? "iron" : "diamond";
            require(("govnoshevanie2:crimson_" + material + "_helmet").equals(
                    String.valueOf(head.get(DataComponents.ITEM_MODEL))), "composite crimson helmet model missing: " + material);
            require(("govnoshevanie2:crimson_" + material).equals(chest.get(DataComponents.EQUIPPABLE)
                    .assetId().map(key -> key.identifier().toString()).orElse("")), "composite crimson armor asset missing: " + material);
        }
        return result;
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    private void finish(Minecraft mc, String error) {
        done = true;
        var output = new LinkedHashMap<String, Object>();
        output.put("error", error);
        output.put("client_ticks", ticks);
        output.put("stages", stages);
        try {
            Files.writeString(work.resolve("client-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(output));
        } catch (Exception failure) { failure.printStackTrace(); }
        mc.stop();
    }
}
