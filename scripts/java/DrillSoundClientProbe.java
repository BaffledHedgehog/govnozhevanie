package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.client.resources.sounds.SoundInstance;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Real-client playback probe for the drill's overlapping ambient sound. */
public final class DrillSoundClientProbe implements ClientModInitializer {
    private static final BlockPos CORE = new BlockPos(-600, 308, 484);
    private static final Identifier SOUND = Identifier.fromNamespaceAndPath("govnoshevanie2", "drill_ambient");
    private static final int MAX_TICKS = 1200;
    private final List<SoundInstance> starts = new ArrayList<>();
    private final List<Integer> startTicks = new ArrayList<>();
    private final List<Long> startNanos = new ArrayList<>();
    private final JsonArray gaps = new JsonArray();
    private final Map<SoundInstance, Boolean> seen = new IdentityHashMap<>();
    private int ticks;
    private int firstSoundTick = -1;
    private int maxActive;
    private int gapStart = -1;
    private int activeCheckStart = -1;
    private boolean pitchCorrect = true;
    private boolean sourceCorrect = true;
    private boolean flagWritten;
    private boolean stopped;
    private boolean listening;
    private final List<Integer> sphereTicks = new ArrayList<>();

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[drill-sound-client] waiting for drill playback");
    }

    private void tick(Minecraft minecraft) {
        if (stopped) return;
        if (!listening) {
            minecraft.getSoundManager().addListener((instance, weightedSounds, volume) -> onSound(instance));
            listening = true;
        }
        if (++ticks > MAX_TICKS) { finish(minecraft, false, "timeout"); return; }
        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (minecraft.player == null || minecraft.level == null || !minecraft.level.hasChunkAt(CORE)) return;
        if (minecraft.player.isDeadOrDying()) { minecraft.player.respawn(); return; }
        int active = 0;
        for (SoundInstance instance : starts) {
            if (minecraft.getSoundManager().isActive(instance)) active++;
        }
        maxActive = Math.max(maxActive, active);
        if (firstSoundTick >= 0 && ticks >= firstSoundTick + 5 && ticks <= firstSoundTick + 240) {
            if (active == 0 && gapStart < 0) gapStart = ticks;
            if (active > 0 && gapStart >= 0) closeGap(ticks - 1);
            if (activeCheckStart < 0) activeCheckStart = ticks;
        }
        if (ticks == firstSoundTick + 241 && gapStart >= 0) closeGap(ticks - 1);
        if (firstSoundTick >= 0 && ticks >= firstSoundTick + 330) {
            finish(minecraft, evaluate(active), active == 0 ? "completed" : "sound_still_active_at_end");
        }
    }

    private void onSound(SoundInstance instance) {
        if (instance.getIdentifier().equals(Identifier.fromNamespaceAndPath("govnoshevanie2", "creaper_charge_sphere"))) {
            sphereTicks.add(ticks); return;
        }
        if (!SOUND.equals(instance.getIdentifier()) || seen.put(instance, Boolean.TRUE) != null) return;
        int startTick = ticks;
        starts.add(instance);
        startTicks.add(startTick);
        startNanos.add(System.nanoTime());
        pitchCorrect &= Math.abs(instance.getPitch() - 1.0F) < 0.001F;
        sourceCorrect &= instance.getSource() == SoundSource.BLOCKS;
        if (firstSoundTick < 0) {
            firstSoundTick = startTick;
            writeStartFlag();
        }
    }

    private void writeStartFlag() {
        try {
            JsonObject flag = new JsonObject();
            flag.addProperty("sound", SOUND.toString());
            flag.addProperty("client_tick", firstSoundTick);
            flag.addProperty("system_nano_time", startNanos.get(0));
            Files.writeString(Minecraft.getInstance().gameDirectory.toPath().resolve("drill-audio-start.flag"), flag.toString());
            flagWritten = true;
        } catch (Exception failure) { failure.printStackTrace(); }
    }

    private void closeGap(int end) {
        if (gaps.size() < 30) {
            JsonObject gap = new JsonObject();
            gap.addProperty("start_tick", gapStart);
            gap.addProperty("end_tick", end);
            gap.addProperty("length_ticks", end - gapStart + 1);
            gaps.add(gap);
        }
        gapStart = -1;
    }

    private boolean evaluate(int activeAtEnd) {
        if (starts.size() < 8 || maxActive < 2 || !pitchCorrect || !sourceCorrect || !flagWritten || activeAtEnd != 0)
            return false;
        for (int i = 1; i < startTicks.size(); i++) {
            int interval = startTicks.get(i) - startTicks.get(i - 1);
            // Initial world/pack loading may delay the first packet, shortening its interval.
            // It must still overlap the next sample; steady-state starts retain the 30-tick cadence.
            if (interval > 32 || i > 1 && Math.abs(interval - 30) > 2) return false;
        }
        return gaps.isEmpty() && sphereTicks.size() == 5;
    }

    private void finish(Minecraft minecraft, boolean passed, String reason) {
        if (stopped) return;
        stopped = true;
        JsonObject result = new JsonObject();
        result.addProperty("passed", passed);
        result.addProperty("reason", reason);
        result.addProperty("sound", SOUND.toString());
        result.addProperty("client_ticks", ticks);
        result.addProperty("first_sound_tick", firstSoundTick);
        result.addProperty("starts", startTicks.size());
        JsonArray tickValues = new JsonArray();
        JsonArray nanoValues = new JsonArray();
        for (int value : startTicks) tickValues.add(value);
        for (long value : startNanos) nanoValues.add(value);
        result.add("start_client_ticks", tickValues);
        result.add("start_system_nano_times", nanoValues);
        result.addProperty("pitch_is_one", pitchCorrect);
        result.addProperty("source_is_blocks", sourceCorrect);
        result.addProperty("max_simultaneously_active", maxActive);
        result.addProperty("active_check_start_tick", activeCheckStart);
        result.add("active_gaps", gaps);
        result.add("sphere_sound_ticks", new com.google.gson.Gson().toJsonTree(sphereTicks));
        boolean activeAtFinish = false;
        for (SoundInstance instance : starts) activeAtFinish |= minecraft.getSoundManager().isActive(instance);
        result.addProperty("active_at_finish", activeAtFinish);
        try { Files.writeString(minecraft.gameDirectory.toPath().resolve("drill-sound-client-result.json"), result.toString()); }
        catch (Exception failure) { failure.printStackTrace(); }
        System.out.println("GV2_DRILL_SOUND_CLIENT " + result);
        minecraft.stop();
    }
}
