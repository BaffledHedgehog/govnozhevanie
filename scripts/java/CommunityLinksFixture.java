package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.timers.TimerQueue;
import java.nio.file.*;
import java.util.*;

/** Internal scheduled-chat fixture; never installs real blocks or entities. */
public final class CommunityLinksFixture implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.beamWork"));
    private static final String INVITE = "govnoshevanie2:community/invite";
    private final Map<String, Object> checks = new LinkedHashMap<>();
    private final long started = System.currentTimeMillis();
    private ServerPlayer player;
    private int stage;
    private long scheduled;
    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (handler.player.getGameProfile().name().equals("GV2BloomTest")) {
                player = handler.player;
                player.setPermanentlyInvulnerable(true); player.setNoGravity(true);
                player.resetFallDistance(); player.setHealth(player.getMaxHealth());
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (player == null || stage == 2) return;
            try {
                if (stage == 0) {
                    Path ready = WORK.resolve("community-client-ready");
                    if (!Files.exists(ready) || Files.getLastModifiedTime(ready).toMillis() < started) return;
                    require(events(server).size() == 1, "load tag registers exactly one native invitation timer");
                    var load = server.getFunctions().get(Govnoshevanie2.id("community/load")).orElseThrow();
                    for (int i = 0; i < 2; i++) server.getFunctions().execute(load, server.getFunctions().getGameLoopSender());
                    require(events(server).size() == 1, "repeated load replaces the timer instead of duplicating it");
                    long now = server.overworld().getGameTime();
                    require(events(server).getFirst().get("trigger_time").getAsLong() == now + 72000,
                            "legacy invitation interval is exactly 3600 seconds");
                    require(server.getFunctions().get(Govnoshevanie2.id("community/invite")).isPresent(),
                            "native invite function parsed successfully");
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                            "schedule function " + INVITE + " 5t replace");
                    scheduled = now; stage = 1;
                } else if (server.overworld().getGameTime() >= scheduled + 10) {
                    var next = events(server);
                    long remaining = next.getFirst().get("trigger_time").getAsLong() - server.overworld().getGameTime();
                    require(next.size() == 1 && remaining >= 71990 && remaining <= 72000,
                            "scheduled invitation broadcasts and reschedules one hour later");
                    checks.put("status", "PASS"); stage = 2; write();
                }
            } catch (Throwable error) {
                error.printStackTrace(); checks.put("status", "FAIL"); checks.put("error", error.toString());
                stage = 2; write(); server.halt(false);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> { if (handler.player == player) cleanup(); });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
    }
    private List<JsonObject> events(MinecraftServer server) {
        var all = TimerQueue.CODEC.encodeStart(JsonOps.INSTANCE, server.getScheduledEvents()).getOrThrow()
                .getAsJsonObject().getAsJsonArray("events");
        var found = new ArrayList<JsonObject>();
        for (var entry : all) if (entry.getAsJsonObject().get("id").getAsString().equals(INVITE)) found.add(entry.getAsJsonObject());
        return found;
    }
    private void require(boolean passed, String check) { if (!passed) throw new AssertionError(check); checks.put(check, true); }
    private void write() {
        try { Files.writeString(WORK.resolve("community-server.json"), new GsonBuilder().setPrettyPrinting().create().toJson(checks)); }
        catch (Exception error) { throw new RuntimeException(error); }
    }
    private void cleanup() {
        if (player != null) { player.setNoGravity(false); player.setPermanentlyInvulnerable(false); player = null; }
    }
}
