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
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Real vanilla-keyboard client test for the native dragon chestplate flight mechanic. */
public final class DragonFlightClientProbe implements ClientModInitializer {
    private static final int MAX_TICKS = 1_200;
    private static final Pattern CHARGE_PATTERN = Pattern.compile("\\b([0-9]{1,3})\\b");
    private static DragonFlightClientProbe active;

    private final Path work = Path.of(System.getProperty("gv2.beamWork"));
    private final long started = System.currentTimeMillis();
    private final Map<String, Object> result = new LinkedHashMap<>();
    private final List<Map<String, Object>> hudSamples = new ArrayList<>();
    private final List<String> correctionRows = new ArrayList<>();
    private int ticks, phase, phaseTicks, settleTicks;
    private int dragonShootCount, glassBreakCount, baselineShootCount, baselineGlassCount;
    private int growlCount, flapCount, baselineGrowlCount, baselineFlapCount;
    private final List<Integer> flapClientTicks = new ArrayList<>();
    private int correctionsAtStart = -1, flightStartTick = -1, exhaustionTick = -1;
    private int airborneTicks, noJumpShootCount = -1;
    private float initialHealth;
    private double maxFlightDistance;
    private Vec3 flightStart;
    private String lastActionBar = "";
    private Double lastCharge;
    private boolean authenticated, readyWritten, listenerInstalled, captureCorrections, finalizing, done;
    private boolean thirdPersonShot, midflightShot, emptyChargeShot, emptyHudShot;
    private boolean chestRemovalSeen;
    private boolean hudLayoutValid = true, lockedRefillSeen, fullRefillSeen;
    private int exhaustPackets, exhaustPairs;
    private boolean exhaustValid = true, exhaustShot;
    private net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket firstJet;

    @Override public void onInitializeClient() {
        active = this;
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[dragon-flight-client] waiting for GV2BloomTest and flight fixture");
    }

    /** Observe the actual directed particle packets received by the vanilla client. */
    public static void recordExhaust(net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket packet) {
        DragonFlightClientProbe probe = active;
        if (probe == null || packet.particle().getType() != net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK) return;
        probe.exhaustPackets++;
        probe.exhaustValid &= packet.count() == 0 && packet.overrideLimiter()
                && Math.abs(packet.yDist() + .5) < 1e-6
                && Math.abs(packet.xMaxSpeed() - 1) < 1e-6
                && Math.abs(packet.yMaxSpeed() - 1) < 1e-6
                && Math.abs(packet.zMaxSpeed() - 1) < 1e-6
                && Math.abs(Math.hypot(packet.xDist(), packet.zDist()) - Math.sqrt(.2225)) < 1e-6;
        if (probe.firstJet == null) { probe.firstJet = packet; return; }
        var first = probe.firstJet;
        Vec3 span = new Vec3(first.x() - packet.x(), first.y() - packet.y(), first.z() - packet.z());
        Vec3 mean = new Vec3((first.xDist() + packet.xDist()) / 2, 0, (first.zDist() + packet.zDist()) / 2);
        probe.exhaustValid &= Math.abs(span.length() - .36) < 1e-6 && Math.abs(span.y) < 1e-6
                && Math.abs(mean.length() - .25) < 1e-6 && Math.abs(span.dot(mean)) < 1e-6;
        probe.exhaustPairs++;
        probe.firstJet = null;
    }

    /** Client mixin callback for the vanilla action-bar packet. */
    public static void recordActionBar(net.minecraft.network.chat.Component text) {
        DragonFlightClientProbe probe = active;
        if (probe == null || !Minecraft.getInstance().isSameThread()) return;
        probe.lastActionBar = text.getString();
        Matcher matcher = CHARGE_PATTERN.matcher(probe.lastActionBar);
        if (matcher.find()) {
            probe.lastCharge = Double.parseDouble(matcher.group(1));
            Map<String, Object> sample = new LinkedHashMap<>();
            sample.put("tick", probe.ticks);
            sample.put("charge_ticks", probe.lastCharge);
            sample.put("text", probe.lastActionBar);
            boolean locked = probe.lastActionBar.startsWith("\uE231");
            int color = -1;
            for (var part : text.toFlatList()) {
                if (part.getString().matches("[0-9]+") && part.getStyle().getColor() != null)
                    color = part.getStyle().getColor().getValue();
                if (part.getString().equals(" ") && !part.getStyle().getFont().equals(
                        net.minecraft.network.chat.FontDescription.DEFAULT)) probe.hudLayoutValid = false;
            }
            int expected = locked ? 0xFF5555 : 0xFF55FF;
            probe.hudLayoutValid &= probe.lastActionBar.matches("[\uE230\uE231] [0-9]{1,3}") && color == expected;
            if (locked && probe.lastCharge > 0) probe.lockedRefillSeen = true;
            if (!locked && probe.lastCharge == 100 && probe.exhaustionTick >= 0) probe.fullRefillSeen = true;
            sample.put("locked", locked);
            sample.put("number_color", color);
            probe.hudSamples.add(sample);
        } else if (probe.lastActionBar.isBlank()) {
            Map<String, Object> sample = new LinkedHashMap<>();
            sample.put("tick", probe.ticks);
            sample.put("charge_ticks", null);
            sample.put("text", "");
            probe.hudSamples.add(sample);
        }
    }

    /** Client mixin callback; corrections are counted only after fixture settling. */
    public static void recordCorrection(int id, double x, double y, double z) {
        DragonFlightClientProbe probe = active;
        if (probe != null && probe.captureCorrections && Minecraft.getInstance().isSameThread())
            probe.correctionRows.add(probe.ticks + ":" + id + ":" + x + "," + y + "," + z);
    }

    private void tick(Minecraft mc) {
        if (done) return;
        if (!listenerInstalled) {
            mc.getSoundManager().addListener((instance, weighted, volume) -> onSound(instance));
            listenerInstalled = true;
        }
        if (++ticks > MAX_TICKS && !finalizing) { finish(mc, "FAIL", "client timeout"); return; }
        if (finalizing) {
            if (fresh("dragon-flight-server-cleaned") || ticks > MAX_TICKS + 80) {
                done = true;
                mc.stop();
            }
            return;
        }
        ServerData server = mc.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (mc.player == null || mc.level == null) { settleTicks = 0; return; }
        if (mc.player.isDeadOrDying()) {
            if (phase == 0 && !captureCorrections) { mc.player.respawn(); settleTicks = 0; return; }
            finish(mc, "FAIL", "player died during flight test"); return;
        }
        if (mc.gui.screen() != null || mc.gui.overlay() != null) { settleTicks = 0; releaseKeys(mc); return; }
        if (!authenticated) {
            mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
            mc.player.connection.sendCommand("login gv2-isolated-render");
            authenticated = true;
        }
        if (!resourcePackReady(mc)) { settleTicks = 0; return; }
        if (!readyWritten) {
            readyWritten = true;
            writeSignal("dragon-flight-client-ready", "resource-pack-loaded");
        }
        if (!fresh("dragon-flight-floor-seen")) {
            if (!mc.level.getBlockState(new BlockPos(0, 200, -8)).is(Blocks.STONE)) {
                settleTicks = 0;
                return;
            }
            writeSignal("dragon-flight-floor-seen", "client-loaded-native-floor");
        }
        if (!fresh("dragon-flight-ready")) { settleTicks = 0; return; }
        if (settleTicks++ < 40) return;
        try {
            switch (phase) {
                case 0 -> begin(mc);
                case 1 -> thirdPerson(mc);
                case 2 -> heldFromGround(mc);
                case 3 -> releaseThenFreshPress(mc);
                case 4 -> waitForBoost(mc);
                case 5 -> boost(mc);
                case 6 -> waitForLanding(mc);
                case 7 -> waitForChestRemoval(mc);
                default -> finish(mc, "FAIL", "invalid phase " + phase);
            }
        } catch (Throwable failure) {
            finish(mc, "FAIL", failure.getClass().getSimpleName() + ": " + failure.getMessage());
        }
    }

    private void begin(Minecraft mc) {
        require(!mc.player.isCreative() && !mc.player.isSpectator(), "fixture did not use survival mode");
        require(mc.player.position().distanceToSqr(.5, 201, -8) < 1.0, "fixture player position mismatch");
        require(mc.level.getBlockState(new BlockPos(0, 200, -8)).is(Blocks.STONE),
                "client did not receive the fixture floor before survival was enabled");
        var chest = mc.player.getItemBySlot(EquipmentSlot.CHEST);
        require(chest.is(Items.IRON_CHESTPLATE), "vanilla iron carrier chestplate not equipped");
        require(Identifier.fromNamespaceAndPath("govnoshevanie2", "dragon_chestplate")
                        .equals(chest.get(DataComponents.ITEM_MODEL)),
                "dragon chestplate item model id missing");
        var equippable = chest.get(DataComponents.EQUIPPABLE);
        require(equippable != null && equippable.assetId().isPresent(), "chestplate lacks native equippable asset");
        result.put("equippable_asset", equippable.assetId().orElseThrow().identifier().toString());
        result.put("equippable_component", true);
        result.put("game_mode", "SURVIVAL");
        result.put("fixture_position", mc.player.position().toString());
        initialHealth = mc.player.getHealth();
        result.put("initial_health", initialHealth);
        require(result.get("equippable_asset").toString().endsWith(":dragon"),
                "dragon chestplate uses an unexpected equipment asset: " + result.get("equippable_asset"));
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        setLook(mc, 0, -40);
        phase = 1;
        phaseTicks = 0;
    }

    private void thirdPerson(Minecraft mc) {
        if (++phaseTicks < 15) return;
        capture(mc, "dragon-flight-third-person.png");
        thirdPersonShot = true;
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        setLook(mc, 0, -40);
        baselineShootCount = dragonShootCount;
        baselineGlassCount = glassBreakCount;
        baselineGrowlCount = growlCount;
        baselineFlapCount = flapCount;
        flapClientTicks.clear();
        correctionsAtStart = correctionRows.size();
        captureCorrections = true;
        phase = 2;
        phaseTicks = airborneTicks = 0;
    }

    /** Keep jump held across the ground-to-air edge. That edge must not activate flight. */
    private void heldFromGround(Minecraft mc) {
        drive(mc, true, true, true);
        phaseTicks++;
        if (!mc.player.onGround()) airborneTicks++;
        if (airborneTicks < 5) {
            if (phaseTicks > 80) throw new AssertionError("player did not jump from the test platform");
            return;
        }
        require(dragonShootCount == baselineShootCount, "holding jump from the ground triggered dragon flight");
        require(lastCharge != null && lastCharge >= 100.0, "ground-held jump consumed flight charge");
        noJumpShootCount = dragonShootCount;
        result.put("held_jump_air_ticks_without_boost", airborneTicks);
        result.put("charge_after_held_jump", lastCharge);
        drive(mc, true, true, false);
        phase = 3;
        phaseTicks = 0;
    }

    private void releaseThenFreshPress(Minecraft mc) {
        drive(mc, true, true, false);
        if (mc.player.onGround()) throw new AssertionError("player landed before the fresh airborne jump press");
        if (++phaseTicks < 2) return;
        drive(mc, true, true, true);
        phase = 4;
        phaseTicks = 0;
    }

    private void waitForBoost(Minecraft mc) {
        drive(mc, true, true, true);
        if (dragonShootCount > baselineShootCount) {
            require(dragonShootCount == baselineShootCount + 1, "boost activation played dragon sound more than once");
            require(noJumpShootCount == baselineShootCount, "ground-held jump unexpectedly activated flight");
            flightStart = mc.player.position();
            flightStartTick = ticks;
            phase = 5;
            phaseTicks = 0;
            result.put("flight_start", flightStart.toString());
            result.put("flight_start_tick", flightStartTick);
            result.put("dragon_shoot_sounds", dragonShootCount - baselineShootCount);
            return;
        }
        if (++phaseTicks > 40) throw new AssertionError("fresh airborne jump press did not activate flight");
    }

    private void boost(Minecraft mc) {
        drive(mc, true, true, true);
        int elapsed = ticks - flightStartTick;
        maxFlightDistance = Math.max(maxFlightDistance, flightStart.distanceTo(mc.player.position()));
        if (elapsed == 20) mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        if (!exhaustShot && elapsed >= 24) { capture(mc, "dragon-flight-exhaust.png"); exhaustShot = true; }
        if (elapsed == 28) mc.options.setCameraType(CameraType.FIRST_PERSON);
        if (!midflightShot && elapsed >= 40) {
            require(lastCharge != null && lastCharge > 0.0 && lastCharge < 100.0,
                    "midflight HUD did not show decreasing charge: " + lastActionBar);
            capture(mc, "dragon-flight-midflight.png");
            midflightShot = true;
        }
        if (dragonShootCount != baselineShootCount + 1) throw new AssertionError("dragon boost sound count changed during flight");
        if (glassBreakCount > baselineGlassCount + 1) throw new AssertionError("exhaustion sound played more than once");
        if (exhaustionTick < 0 && ((lastCharge != null && lastCharge <= 0.0)
                || glassBreakCount > baselineGlassCount)) exhaustionTick = ticks;
        if (exhaustionTick >= 0) {
            if (glassBreakCount == baselineGlassCount && ticks - exhaustionTick <= 5) return;
            require(glassBreakCount == baselineGlassCount + 1, "missing single glass exhaustion sound");
            if ((lastCharge == null || lastCharge > 0.0) && ticks - exhaustionTick <= 5) return;
            require(lastCharge != null && lastCharge <= 0.0, "HUD did not reach zero charge: " + lastActionBar);
            int activeTicks = exhaustionTick - flightStartTick;
            require(activeTicks >= 90 && activeTicks <= 110,
                    "flight did not last about five seconds: " + activeTicks + " ticks");
            // Screenshot.grab captures the last completed frame, so let the zero HUD render first.
            if (ticks - exhaustionTick < 4) return;
            result.put("exhaustion_tick", exhaustionTick);
            result.put("flight_ticks_to_exhaustion", activeTicks);
            capture(mc, "dragon-flight-empty-charge.png");
            emptyChargeShot = true;
            releaseKeys(mc);
            phase = 6;
            phaseTicks = 0;
            return;
        }
        if (elapsed > 130) throw new AssertionError("flight did not exhaust near its 100-tick limit");
    }

    private void waitForLanding(Minecraft mc) {
        releaseKeys(mc);
        int elapsed = ticks - exhaustionTick;
        maxFlightDistance = Math.max(maxFlightDistance, flightStart.distanceTo(mc.player.position()));
        if (elapsed > 500) throw new AssertionError("player did not land naturally after exhaustion");
        if (!mc.player.onGround()) return;
        if (++phaseTicks == 20) capture(mc, "dragon-flight-refill.png");
        if (phaseTicks < 105) return;
        require(!mc.player.isDeadOrDying(), "player died on landing");
        require(Math.abs(mc.player.getHealth() - initialHealth) < 0.001F, "fall damage changed player health");
        require(maxFlightDistance > 30, "boost moved less than 30 blocks: " + maxFlightDistance);
        result.put("extra_position_corrections", correctionRows.size() - correctionsAtStart);
        result.put("position_correction_rows", new ArrayList<>(correctionRows));
        result.put("takeoff_growl_count", growlCount - baselineGrowlCount);
        result.put("flight_flap_count", flapCount - baselineFlapCount);
        require(correctionRows.size() == correctionsAtStart, "server sent " + (correctionRows.size() - correctionsAtStart)
                + " position corrections; first: " + correctionRows.stream().limit(3).toList());
        result.put("maximum_distance", maxFlightDistance);
        result.put("landed_naturally", true);
        result.put("health_after_landing", mc.player.getHealth());
        result.put("exhaustion_sound_count", glassBreakCount - baselineGlassCount);
        require(growlCount - baselineGrowlCount == 1, "takeoff must play one dragon growl while jump remains held");
        require(flapCount - baselineFlapCount == 34, "one hundred boost ticks must play 34 wing flaps at three-tick intervals");
        result.put("flap_client_ticks", new ArrayList<>(flapClientTicks));
        require(hudLayoutValid, "HUD must contain one icon and integer ticks with default-font spacing and correct color");
        require(lockedRefillSeen && fullRefillSeen, "exhausted HUD must stay red while refilling and become light purple only at 100");
        result.put("single_icon_integer_tick_hud", hudLayoutValid);
        result.put("locked_refill_red_until_full", lockedRefillSeen && fullRefillSeen);
        writeSignal("dragon-flight-remove-chest", "remove");
        phase = 7;
        phaseTicks = 0;
    }

    private void waitForChestRemoval(Minecraft mc) {
        releaseKeys(mc);
        if (!mc.player.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) {
            if (++phaseTicks > 80) throw new AssertionError("server did not remove the test chestplate");
            return;
        }
        if (!chestRemovalSeen) { chestRemovalSeen = true; phaseTicks = 0; }
        if (++phaseTicks < 3) return;
        require(lastActionBar.isBlank(), "flight action bar remained after chestplate removal: " + lastActionBar);
        capture(mc, "dragon-flight-empty-hud.png");
        emptyHudShot = true;
        result.put("hud_cleared_after_unequip", true);
        result.put("hud_samples", hudSamples);
        result.put("dragon_shoot_sound_count", dragonShootCount - baselineShootCount);
        result.put("glass_exhaustion_sound_count", glassBreakCount - baselineGlassCount);
        require(thirdPersonShot && midflightShot && emptyChargeShot && emptyHudShot,
                "one or more required screenshots are missing");
        require(exhaustShot && exhaustPackets >= 180 && exhaustPairs >= 90 && exhaustValid,
                "missing or invalid paired MK2 exhaust: " + exhaustPackets + " packets, " + exhaustPairs + " pairs");
        finish(mc, "PASS", "native-key flight, exhaustion, landing and HUD checks passed");
    }

    private void drive(Minecraft mc, boolean up, boolean sprint, boolean jump) {
        mc.options.keyUp.setDown(up);
        mc.options.keySprint.setDown(sprint);
        mc.options.keyJump.setDown(jump);
    }

    private void releaseKeys(Minecraft mc) {
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyRight.setDown(false);
        mc.options.keySprint.setDown(false);
        mc.options.keyJump.setDown(false);
    }

    private void setLook(Minecraft mc, float yaw, float pitch) {
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        mc.player.setOldRot();
    }

    private void onSound(SoundInstance instance) {
        String path = instance.getIdentifier().getPath();
        if (path.endsWith("ender_dragon.shoot")) dragonShootCount++;
        if (path.endsWith("ender_dragon.growl")) growlCount++;
        if (path.endsWith("ender_dragon.flap")) { flapCount++; flapClientTicks.add(ticks); }
        if (path.endsWith("block.glass.break") || path.equals("glass")) glassBreakCount++;
    }

    private boolean resourcePackReady(Minecraft mc) {
        Identifier font = Identifier.fromNamespaceAndPath("govnoshevanie2", "font/tab_hearts.json");
        try { return mc.getResourceManager().getResource(font).isPresent(); }
        catch (Exception notReady) { return false; }
    }

    private void capture(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, result -> { });
    }

    private boolean fresh(String name) {
        try { return Files.getLastModifiedTime(work.resolve(name)).toMillis() >= started; }
        catch (Exception missing) { return false; }
    }

    private void writeSignal(String name, String content) {
        try { Files.createDirectories(work); Files.writeString(work.resolve(name), content); }
        catch (Exception failure) { throw new RuntimeException(failure); }
    }

    private void finish(Minecraft mc, String status, String message) {
        if (done) return;
        finalizing = true;
        releaseKeys(mc);
        captureCorrections = false;
        result.put("status", status);
        result.put("message", message);
        result.put("ticks", ticks);
        result.put("phase", phase);
        result.put("dragon_shoot_sounds", dragonShootCount - baselineShootCount);
        result.put("glass_exhaustion_sounds", glassBreakCount - baselineGlassCount);
        result.put("exhaust_particle_packets", exhaustPackets);
        result.put("exhaust_pairs", exhaustPairs);
        result.put("paired_exhaust_valid", exhaustValid);
        result.put("exhaust_screenshot", exhaustShot ? "dragon-flight-exhaust.png" : "");
        result.put("hud_samples", hudSamples);
        result.put("screenshots", List.of(thirdPersonShot ? "dragon-flight-third-person.png" : "",
                midflightShot ? "dragon-flight-midflight.png" : "",
                emptyChargeShot ? "dragon-flight-empty-charge.png" : "",
                lockedRefillSeen ? "dragon-flight-refill.png" : "",
                emptyHudShot ? "dragon-flight-empty-hud.png" : ""));
        try { Files.createDirectories(work); Files.writeString(work.resolve("dragon-flight-client-result.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(result)); }
        catch (Exception failure) { failure.printStackTrace(); }
        writeSignal("dragon-flight-client-done", status);
        System.out.println("[dragon-flight-client] " + status + ": " + message);
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
