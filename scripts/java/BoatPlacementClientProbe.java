package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Runs normal client boat-item use against the disposable server water tank. */
public final class BoatPlacementClientProbe implements ClientModInitializer {
    private static final String[] CASES = {"above_oak", "above_chest", "under_oak", "under_chest"};
    private static final AABB TANK = new AABB(50, 79, 50, 61, 89, 61);
    private final List<Map<String, Object>> results = new ArrayList<>();
    private final List<Map<String, Object>> trace = new ArrayList<>();
    private Path work;
    private int ticks, phase = -1, age, settlingTicks;
    private boolean authenticated, used, finished,ready;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[boat-placement-client] registered");
    }

    private void tick(Minecraft mc) {
        if (finished) return;
        if (++ticks > 1500) { finish(mc, "TIMEOUT"); return; }
        if (mc.player == null || mc.level == null || mc.gui.screen() != null || mc.gui.overlay() != null) {
            settlingTicks = 0;
            return;
        }
        if (work == null) work = Path.of(System.getProperty("gv2.boatWork",
                mc.gameDirectory.toPath().resolve("../.tools/boat-placement").normalize().toString()));
        ServerData server = mc.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED) {
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        }
        if (!authenticated) {
            mc.player.connection.sendCommand("register gv2-boat-placement gv2-boat-placement");
            mc.player.connection.sendCommand("login gv2-boat-placement");
            authenticated = true;
        }
        if (++settlingTicks < 25) return;
        try {
            if(!ready){Files.createDirectories(work);Files.writeString(work.resolve("client-ready"),"ready");ready=true;}
            if (phase < 0) {
                if (!Files.exists(work.resolve(CASES[0] + "-ready"))) return;
                phase = 0;
                age = 0;
                used = false;
            }
            if (phase >= CASES.length) { finish(mc, checksPass() ? "PASS" : "FAIL"); return; }

            String testCase = CASES[phase];
            if (!Files.exists(work.resolve(testCase + "-ready"))) return;
            age++;
            if (!used && age >= 4) {
                boolean above = phase < 2;
                mc.player.getInventory().setSelectedSlot(0);
                mc.player.setYRot(0.0F);
                mc.player.setXRot(above ? 80.0F : 0.0F);
                mc.player.setYHeadRot(0.0F);
                mc.player.setOldRot();
                int countBefore = mc.player.getMainHandItem().getCount();
                var result = mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
                Map<String, Object> record = new LinkedHashMap<>();
                record.put("case", testCase); record.put("use_result", String.valueOf(result));
                record.put("held_before", countBefore); record.put("player_position", mc.player.position().toString());
                record.put("eye_in_water", mc.player.isEyeInFluid(net.minecraft.tags.FluidTags.WATER));
                results.add(record);
                Files.writeString(work.resolve(testCase + "-used"), "used");
                used = true;
            }

            if (used && age <= 104) recordEntities(mc, testCase, age);
            if (used && age >= 104) {
                int countAfter = mc.player.getMainHandItem().getCount();
                results.getLast().put("held_after", countAfter);
                results.getLast().put("client_boats_seen", trace.stream()
                        .filter(row -> testCase.equals(row.get("case")) && Boolean.TRUE.equals(row.get("present"))).count());
                results.getLast().put("one_item_consumed", countAfter == 63
                        && ((Number) results.getLast().get("held_before")).intValue() == 64);
                var settled=trace.stream().filter(row -> testCase.equals(row.get("case"))
                        && ((Number)row.get("tick")).intValue()>=74).toList();
                boolean underSurface = !settled.isEmpty()&&settled.stream().allMatch(row -> Boolean.TRUE.equals(row.get("present"))
                        && !Boolean.TRUE.equals(row.get("under_water"))
                        && ((Number) row.getOrDefault("y", Double.NEGATIVE_INFINITY)).doubleValue() >= 83.3);
                results.getLast().put("reached_surface", underSurface);
                Files.writeString(work.resolve(testCase+"-observed"),"ready");
                phase++;
                age = 0;
                used = false;
            }
        } catch (Exception exception) {
            results.add(Map.of("error", exception.toString()));
            finish(mc, "FAIL");
        }
    }

    private void recordEntities(Minecraft mc, String testCase, int age) {
        List<AbstractBoat> boats = mc.level.getEntitiesOfClass(AbstractBoat.class, TANK, boat -> true);
        if (boats.isEmpty()) {
            trace.add(Map.of("case", testCase, "tick", age, "present", false,
                    "held", mc.player.getMainHandItem().getCount()));
            return;
        }
        for (AbstractBoat boat : boats) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("case", testCase); row.put("tick", age); row.put("present", true);
            row.put("boat_type", boat.getType().toString()); row.put("id", boat.getId());
            row.put("x", boat.getX()); row.put("y", boat.getY()); row.put("z", boat.getZ());
            row.put("in_water", boat.isInWater()); row.put("under_water", boat.isUnderWater());
            row.put("held", mc.player.getMainHandItem().getCount());
            trace.add(row);
        }
    }

    private void finish(Minecraft mc, String status) {
        if (finished) return;
        finished = true;
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("status", status); output.put("cases", results); output.put("trace", trace);
        try {
            Files.createDirectories(work);
            Files.writeString(work.resolve("client.json"), new GsonBuilder().setPrettyPrinting().create().toJson(output));
            Files.writeString(work.resolve("client-finished"), status);
        } catch (Exception exception) { exception.printStackTrace(); }
        System.out.println("GV2_BOAT_PLACEMENT_CLIENT " + status + " cases=" + results.size() + " samples=" + trace.size());
        mc.stop();
    }

    private boolean checksPass() {
        if (results.size() != CASES.length) return false;
        for (Map<String, Object> result : results) {
            if (!Boolean.TRUE.equals(result.get("one_item_consumed"))) return false;
            if (!Boolean.TRUE.equals(result.get("reached_surface"))) return false;
            boolean expectedUnderwater = String.valueOf(result.get("case")).startsWith("under_");
            if (!Boolean.valueOf(expectedUnderwater).equals(result.get("eye_in_water"))) return false;
            if (((Number) result.getOrDefault("client_boats_seen", 0L)).longValue() == 0) return false;
        }
        return true;
    }
}
