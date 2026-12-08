package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Display.ItemDisplay;
import net.minecraft.world.entity.Entity;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Captures the natural outline/composite at three pulse ages without OS input. */
public final class ResonatorRangeClient implements ClientModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.bloomWork"));
    private final Map<String, Object> result = new LinkedHashMap<>();
    private int ticks, authAge, activeAge, shot;
    private boolean auth, requested, done;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            try {
                if (done) return;
                if (++ticks > 900) throw new AssertionError("Resonator range client timed out");
                if (mc.getCurrentServer() != null)
                    mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
                if (mc.player == null || mc.level == null || mc.gui.screen() != null || mc.gui.overlay() != null) return;
                if (!auth) {
                    mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
                    mc.player.connection.sendCommand("login gv2-isolated-render");
                    auth = true;
                    return;
                }
                if (++authAge < 50) return;
                if (!Files.exists(work.resolve("resonator-range-scene-ready.txt"))) return;
                mc.player.setYRot(0);
                mc.player.setXRot(0);
                mc.player.setOldRot();
                if (!requested) {
                    Files.writeString(work.resolve("resonator-range-request.txt"), "start");
                    requested = true;
                    return;
                }
                if (!Files.exists(work.resolve("resonator-range-active.txt"))) return;
                activeAge++;
                int[] ages = {10, 30, 60};
                if (shot >= ages.length || activeAge < ages[shot]) return;
                String label = System.getProperty("gv2.bloomLabel", "current") + "-resonator-range-" + ages[shot] + ".png";
                Screenshot.grab(mc.gameDirectory, label, mc.gameRenderer.mainRenderTarget(), 1, ignored -> {});
                var markers = markerMetrics(mc);
                result.put("age_" + ages[shot], Map.of(
                        "camera", mc.player.position().toString(),
                        "yaw", mc.player.getYRot(),
                        "pitch", mc.player.getXRot(),
                        "post_effect", String.valueOf(GameRenderer.END_OF_FRAME_POST_EFFECT),
                        "markers", markers));
                if (ages[shot] == 30 && !Boolean.TRUE.equals(markers.get("near_three_present")))
                    throw new AssertionError("client did not receive the 3-block resonator marker: " + markers);
                shot++;
                if (shot == ages.length) finish(mc, null);
            } catch (Throwable failure) {
                finish(mc, failure.toString());
            }
        });
    }

    private Map<String, Object> markerMetrics(Minecraft mc) {
        var distances = new java.util.ArrayList<Double>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ItemDisplay display) || display.itemRenderState() == null) continue;
            var item = display.itemRenderState().itemStack();
            var model = item.get(DataComponents.ITEM_MODEL);
            if (model == null || !model.toString().equals("govnoshevanie2:resonator_marker")) continue;
            distances.add(display.position().distanceTo(mc.player.getEyePosition()));
        }
        distances.sort(Double::compareTo);
        long nearThree = distances.stream().filter(distance -> distance >= 2.5 && distance <= 4.5).count();
        return Map.of("count", distances.size(), "distances", distances,
                "near_three_count", nearThree, "near_three_present", nearThree > 0);
    }

    private void finish(Minecraft mc, String error) {
        done = true;
        result.put("error", error);
        result.put("client_ticks", ticks);
        try {
            Files.writeString(work.resolve("resonator-range-client-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(result));
        } catch (Exception failure) {
            failure.printStackTrace();
        }
        mc.stop();
    }
}
