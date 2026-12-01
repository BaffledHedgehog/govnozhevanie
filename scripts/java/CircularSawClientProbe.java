package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native client animation, periodic saw audio, and unpowered idle check. */
public final class CircularSawClientProbe implements ClientModInitializer {
    private static final java.util.Set<Long> CRACKS = new java.util.HashSet<>();
    public static void crack(BlockPos pos, int stage) {
        if (stage >= 0 && pos.getX() >= 1 && pos.getX() <= 3 && pos.getY() >= 140 && pos.getY() <= 142
                && pos.getZ() >= -1 && pos.getZ() <= 1) CRACKS.add(pos.asLong());
    }
    private static final Identifier SAW_BLADE = Identifier.fromNamespaceAndPath("govnoshevanie2", "circular_saw_blade");
    private static final Identifier SAW_SOUND = Identifier.fromNamespaceAndPath("govnoshevanie2", "steel_saw");
    private final Map<String, Object> checks = new LinkedHashMap<>();
    private final List<SoundInstance> starts = new ArrayList<>();
    private final IdentityHashMap<SoundInstance, Boolean> seen = new IdentityHashMap<>();
    private int ticks, phase, age, stableTicks, readySeen = -1, cutSeen = -1;
    private boolean done, authenticated, listener, readySignalSent;
    private Path work;
    private Display.ItemDisplay blade;
    private String previousRotation;
    private boolean rotationChanged;
    private final long started = System.currentTimeMillis();

    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }

    private void tick(Minecraft mc) {
        if (done) return;
        if (!listener) {
            mc.getSoundManager().addListener((instance, weighted, volume) -> {
                if (SAW_SOUND.equals(instance.getIdentifier()) && seen.put(instance, Boolean.TRUE) == null) {
                    starts.add(instance); soundTicks.add(ticks);
                }
            });
            listener = true;
        }
        if (++ticks > 2000) { finish(mc, "FAIL", "timeout at phase " + phase); return; }
        var server = mc.getCurrentServer();
        if (server != null) server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (mc.player == null || mc.level == null || mc.gui.screen() != null || mc.gui.overlay() != null) return;
        if (work == null) work = mc.gameDirectory.toPath().getParent();
        if (!authenticated) {
            mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
            mc.player.connection.sendCommand("login gv2-isolated-render"); authenticated = true;
        }
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.options.keyUp.setDown(false); mc.options.keyShift.setDown(false);
        mc.player.setYRot(0); mc.player.setXRot(25); mc.player.setOldRot();
        age++;
        try {
            if (!readySignalSent && age >= 20 && mc.getResourceManager().getResource(
                    Identifier.fromNamespaceAndPath("govnoshevanie2", "models/item/circular_saw_blade.json")).isPresent()) {
                Files.writeString(signal("client-ready"), "resource pack enabled; no loading overlay");
                readySignalSent = true;
            }
            if (phase == 0) {
                if (!fresh(signal("ready"))) return;
                if (readySeen < 0) { readySeen = ticks; return; }
                if (ticks - readySeen < 40) return;
                blade = findBlade(mc);
                require(blade != null, "server attached one native circular saw blade item display");
                require(starts.isEmpty(), "idle saw emits no steel_saw sound");
                shot(mc, "circular-saw-idle.png");
                rotationChanged = false; previousRotation = rotation(blade); age = 0;
                phase = 1;
            } else if (phase == 1) {
                var now = rotation(blade);
                if (!now.equals(previousRotation)) rotationChanged = true;
                previousRotation = now;
                if (age < 40) return;
                require(rotationChanged, "paid saw blade rotates in its native item display");
                Files.writeString(signal("cut"), "cut");
                phase = 2; age = 0;
            } else if (phase == 2) {
                if (!fresh(signal("cut-done"))) return;
                if (cutSeen < 0) { cutSeen = ticks; return; }
                if (ticks - cutSeen < 20) return;
                require(starts.size() >= 2, "native steel_saw work loop starts repeatedly while cutting (starts=" + starts.size() + ")");
                require(activeSounds(mc) == 0, "cutting audio instances are inactive after the tree job ends");
                require(!CRACKS.contains(new BlockPos(2, 141, 0).asLong()), "inner canopy block receives no crack animation");
                require(CRACKS.contains(new BlockPos(1, 141, 0).asLong()), "outer canopy leaf receives native crack animation");
                checks.put("saw_sound_start_ticks", List.copyOf(soundTicks));
                Files.writeString(signal("unpower"), "stop");
                phase = 3; age = 0;
            } else if (phase == 3) {
                if (!fresh(signal("unpowered")) || age < 20) return;
                blade = findBlade(mc);
                require(blade != null, "blade display remains attached while unpowered");
                previousRotation = rotation(blade); age = 0; stableTicks = 0; phase = 4;
                shot(mc, "circular-saw-stopped.png");
            } else if (phase == 4) {
                String now = rotation(blade);
                if (now.equals(previousRotation)) stableTicks++; else stableTicks = 0;
                previousRotation = now;
                if (age < 30) return;
                require(stableTicks >= 25, "unpowered blade settles and remains still");
                require(activeSounds(mc) == 0, "unpowered saw has no active steel_saw sound");
                finish(mc, "PASS", "circular saw visual and audio checks passed");
            }
        } catch (Throwable failure) { finish(mc, "FAIL", failure.toString()); }
    }

    private final List<Integer> soundTicks = new ArrayList<>();

    private Display.ItemDisplay findBlade(Minecraft mc) {
        Display.ItemDisplay found = null;
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Display.ItemDisplay display) || display.itemRenderState() == null) continue;
            var stack = display.itemRenderState().itemStack();
            var model = stack.get(DataComponents.ITEM_MODEL);
            if (SAW_BLADE.equals(model)) {
                if (found != null) throw new AssertionError("more than one saw blade display visible");
                found = display;
            }
        }
        return found;
    }

    private String rotation(Display.ItemDisplay display) {
        var q = display.renderState().transformation().get(1F).leftRotation();
        return Float.floatToIntBits(q.x()) + ":" + Float.floatToIntBits(q.y()) + ":"
                + Float.floatToIntBits(q.z()) + ":" + Float.floatToIntBits(q.w());
    }
    private int activeSounds(Minecraft mc) {
        int active = 0;
        for (var sound : starts) if (mc.getSoundManager().isActive(sound)) active++;
        return active;
    }
    private void require(boolean passed, String label) { if (!passed) throw new AssertionError(label); checks.put(label, true); }
    private Path signal(String name) { return work.resolve("saw-render-" + name); }
    private boolean fresh(Path path) {
        try { return Files.getLastModifiedTime(path).toMillis() >= started; }
        catch (Exception ignored) { return false; }
    }
    private void shot(Minecraft mc, String name) { Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, ignored -> {}); }
    private void finish(Minecraft mc, String status, String detail) {
        if (done) return;
        done = true; mc.options.keyUp.setDown(false); mc.options.keyShift.setDown(false);
        checks.put("status", status); checks.put("phase", phase); checks.put("detail", detail);
        checks.put("saw_sound_starts", starts.size()); checks.put("saw_sound_start_ticks", List.copyOf(soundTicks));
        try { Files.writeString(work.resolve("circular-saw-client.json"), new GsonBuilder().setPrettyPrinting().create().toJson(checks)); }
        catch (Exception failure) { failure.printStackTrace(); }
        mc.stop();
    }
}
