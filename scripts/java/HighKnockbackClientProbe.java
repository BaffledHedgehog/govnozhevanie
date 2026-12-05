package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Observes vanilla physics and packets; never injects operating-system input. */
public final class HighKnockbackClientProbe implements ClientModInitializer {
    private static HighKnockbackClientProbe instance;
    private Path work;
    private int age, stable, stage = -1, motionAge, corrections, motionPackets;
    private boolean finished, armed, sampled, active;
    private Vec3 start;
    private double maxSpeed, maxDistance;
    private final List<Map<String,Object>> rounds = new ArrayList<>();
    @Override public void onInitializeClient() {
        instance = this;
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }
    public static void motion(int id, Vec3 velocity) {
        var client = Minecraft.getInstance();
        if (instance != null && instance.active && client.isSameThread()
                && client.player != null && id == client.player.getId()) {
            instance.motionPackets++;
            instance.maxSpeed = Math.max(instance.maxSpeed, velocity.length());
        }
    }
    public static void correction() {
        if (instance != null && instance.active && Minecraft.getInstance().isSameThread()) instance.corrections++;
    }
    private void tick(Minecraft client) {
        if (finished) return;
        if (++age > 3600) { finish(client, "TIMEOUT"); return; }
        if (client.player == null || client.level == null || client.gui.screen() != null || client.gui.overlay() != null) return;
        if (work == null) work = Path.of(System.getProperty("gv2.highKbWork"));
        if (!Files.exists(work.resolve("server-ready.json"))) return;
        if (stage < 0) {
            if (++stable < 35) return;
            client.player.connection.sendChat("gv2_highkb_ready");
            stage = 0;
            write("client-stage.json", "{\"stage\":0}");
            return;
        }
        if (stage >= 3) { if (Files.exists(work.resolve("server-result.json"))) finish(client, "CAPTURED"); return; }
        if (sampled) {
            if (Files.exists(work.resolve("server-round-" + stage + ".json"))) {
                stage++; armed = sampled = false; stable = 0;
            }
            return;
        }
        if (!fileStage("arm-stage.json", stage)) return;
        if (!armed) {
            if (Math.abs(client.player.getY() - 300) > .02 || client.player.getDeltaMovement().length() > .001) {
                stable = 0; return;
            }
            if (++stable < 35) return;
            start = client.player.position();
            maxSpeed = maxDistance = 0;
            motionPackets = corrections = motionAge = 0;
            active = armed = true;
            write("client-armed.json", "{\"stage\":" + stage + "}");
            return;
        }
        if (!sampled) {
            if (motionPackets == 0) return;
            maxDistance = Math.max(maxDistance, client.player.position().distanceTo(start));
            if (++motionAge < 3) return;
            active = false;
            rounds.add(new LinkedHashMap<>(Map.of("level", new int[]{0,2,1000}[stage],
                    "receivedSpeed", maxSpeed, "distance", maxDistance, "motionPackets", motionPackets,
                    "correctionPackets", corrections)));
            client.player.setDeltaMovement(Vec3.ZERO);
            write("client-observed-" + stage + ".json", "{}");
            sampled = true;
        }
        if (Files.exists(work.resolve("server-round-" + stage + ".json"))) {
            stage++; armed = sampled = false; stable = 0;
        }
    }
    private boolean fileStage(String file, int wanted) {
        try { return JsonParser.parseString(Files.readString(work.resolve(file))).getAsJsonObject().get("stage").getAsInt() == wanted; }
        catch (Exception ignored) { return false; }
    }
    private void write(String name, String value) {
        try { Files.writeString(work.resolve(name), value); }
        catch (Exception error) { throw new RuntimeException(error); }
    }
    private double number(int i, String key) { return ((Number) rounds.get(i).get(key)).doubleValue(); }
    private void finish(Minecraft client, String reason) {
        if (finished) return;
        finished = true; active = false;
        boolean pass = reason.equals("CAPTURED") && rounds.size() == 3;
        if (pass) pass = rounds.stream().allMatch(r -> ((Number) r.get("motionPackets")).intValue() > 0
                && ((Number) r.get("correctionPackets")).intValue() == 0)
                && number(1,"receivedSpeed") > number(0,"receivedSpeed") * 1.1
                && number(2,"receivedSpeed") > number(1,"receivedSpeed") * 10
                && number(2,"distance") > 100;
        write("client-result.json", new GsonBuilder().setPrettyPrinting().create().toJson(
                Map.of("status", pass ? "PASS" : "FAIL", "reason", reason, "rounds", rounds)));
        client.stop();
    }
}
