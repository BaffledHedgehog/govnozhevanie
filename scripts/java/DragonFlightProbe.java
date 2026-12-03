package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Console-only native checks for Dragon Chestplate input edges and player NBT state. */
public final class DragonFlightProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private boolean done;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::runOnce);
    }

    private void runOnce(MinecraftServer server) {
        if (done) return;
        done = true;
        try {
            ServerLevel level = server.overworld();
            GameProfile profile = new GameProfile(UUID.nameUUIDFromBytes(
                    "GV2DragonFlightProbe".getBytes(java.nio.charset.StandardCharsets.UTF_8)), "GV2FlightProbe");
            ServerPlayer actor = fake(server, level, profile);
            actor.setGameMode(GameType.SURVIVAL);
            actor.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Content.DRAGON_CHESTPLATE));
            actor.setSprinting(true);
            sprintInput(actor, true);
            actor.setOnGround(true);

            DragonChestplate.input(actor, true, false);
            check(!DragonChestplate.immuneToFall(actor), "jump held from ground does not start flight");
            actor.setOnGround(false);
            DragonChestplate.input(actor, true, true);
            check(!DragonChestplate.immuneToFall(actor), "ground-held jump remains non-triggering after takeoff");

            DragonChestplate.input(actor, false, true);
            DragonChestplate.input(actor, true, false);
            double initialYVelocity = actor.getDeltaMovement().y;
            DragonChestplate.tick(actor);
            check(DragonChestplate.immuneToFall(actor), "fresh airborne jump edge starts fall-protected flight");
            check(DragonChestplate.isBoosting(actor.getUUID()), "charge-consuming tick enables the shared Grim movement gate");
            check(Math.abs(actor.getDeltaMovement().y - initialYVelocity - net.minecraft.world.entity.LivingEntity.BASE_JUMP_POWER) < 1e-6,
                    "takeoff adds exactly one vanilla jump vertical impulse");
            double launchedYVelocity = actor.getDeltaMovement().y;

            TagValueOutput saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            actor.saveWithoutId(saved);
            CompoundTag snapshot = saved.buildResult();
            check(snapshot.getBooleanOr("gv2DragonFallImmune", false), "native player save persists fall protection");
            check(snapshot.getIntOr("gv2DragonFlightCharge", -1) == 99,
                    "native player save persists remaining tick charge");

            ServerPlayer restored = fake(server, level, profile);
            restored.setGameMode(GameType.SURVIVAL);
            restored.setOnGround(false);
            restored.setHealth(20.0F);
            restored.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), snapshot));
            check(DragonChestplate.immuneToFall(restored), "fall immunity survives player NBT reload while airborne");
            float health = restored.getHealth();
            boolean fallDamageApplied = restored.causeFallDamage(100.0, 1.0F, level.damageSources().fall());
            check(!fallDamageApplied && restored.getHealth() == health,
                    "native fall damage pipeline is blocked after state reload");

            for (int i = 0; i < 19; i++) DragonChestplate.tick(actor);
            check(charge(actor) == 80, "one airborne press sustains twenty boost ticks without more input packets");
            check(Math.abs(actor.getDeltaMovement().y - launchedYVelocity) < 1e-6,
                    "held acceleration does not repeat the takeoff jump impulse");
            actor.setSprinting(false);
            DragonChestplate.tick(actor);
            check(charge(actor) == 79 && DragonChestplate.isBoosting(actor.getUUID()),
                    "cancelled native sprint does not stop boost while the sprint key stays held");
            sprintInput(actor, false);
            DragonChestplate.tick(actor);
            check(!DragonChestplate.isBoosting(actor.getUUID()), "pausing acceleration ends the Grim movement exemption");
            check(charge(actor) == 79, "paused acceleration does not recharge in the air");
            actor.setSprinting(true);
            sprintInput(actor, true);
            DragonChestplate.tick(actor);
            check(charge(actor) == 78, "held airborne press resumes after sprint key resumes without another jump click");
            DragonChestplate.input(actor, false, true);
            DragonChestplate.tick(actor);
            check(charge(actor) == 78, "released jump stops consuming charge in midair");
            DragonChestplate.input(actor, true, false);
            DragonChestplate.tick(actor);
            check(charge(actor) == 77, "partial charge can be reused before full refill");
            for (int i = 0; i < 77; i++) DragonChestplate.tick(actor);
            check(charge(actor) == 0 && locked(actor), "exactly one hundred active ticks exhaust and lock the reserve");
            var emptySave = flightData(actor);
            DragonChestplate.readPlayerData(restored, TagValueInput.create(ProblemReporter.DISCARDING,
                    level.registryAccess(), emptySave));
            check(locked(restored) && charge(restored) == 0, "exhaustion lock survives a save and reload");
            actor.setOnGround(true);
            DragonChestplate.tick(actor);
            check(charge(actor) == 1 && locked(actor), "ground regeneration keeps an exhausted reserve locked");
            actor.setOnGround(false);
            DragonChestplate.input(actor, false, true);
            DragonChestplate.input(actor, true, false);
            for (int i = 0; i < 10; i++) DragonChestplate.tick(actor);
            check(charge(actor) == 1 && locked(actor), "new airborne presses cannot bypass exhaustion or recharge in air");
            check(!DragonChestplate.isBoosting(actor.getUUID()), "exhausted airborne reserve does not exempt ordinary movement");
            actor.setOnGround(true);
            for (int i = 0; i < 98; i++) DragonChestplate.tick(actor);
            check(charge(actor) == 99 && locked(actor), "recharging to ninety nine stays locked even while sprinting");
            DragonChestplate.tick(actor);
            check(charge(actor) == 100 && !locked(actor), "full one hundred tick reserve releases the exhaustion lock");
            actor.setOnGround(false);
            DragonChestplate.tick(actor);
            check(charge(actor) == 100, "ground contact invalidates the previously held airborne press");
            DragonChestplate.input(actor, false, true);
            DragonChestplate.input(actor, true, false);
            DragonChestplate.tick(actor);
            check(charge(actor) == 99, "fresh airborne hold works after full recharge");

            writeResult();
            System.out.println("GV2_DRAGON_FLIGHT_NATIVE " + (checks.stream().allMatch(s -> s.endsWith(" PASS")) ? "PASS" : "FAIL")
                    + " " + checks);
        } catch (Throwable failure) {
            checks.add("probe-exception FAIL " + failure);
            try { writeResult(); } catch (Exception ignored) { }
            System.out.println("GV2_DRAGON_FLIGHT_NATIVE FAIL " + failure);
            failure.printStackTrace();
        } finally {
            if (!Boolean.getBoolean("gv2.keepProbeServer")) server.halt(false);
        }
    }

    private ServerPlayer fake(MinecraftServer server, ServerLevel level, GameProfile profile) {
        ServerPlayer player = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        player.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(player);
        player.setPos(0.5, 180.0, 0.5);
        return player;
    }

    private void check(boolean passed, String label) {
        checks.add(label + (passed ? " PASS" : " FAIL"));
        if (!passed) throw new AssertionError(label);
    }

    private static void sprintInput(ServerPlayer player, boolean held) {
        player.setLastClientInput(new net.minecraft.world.entity.player.Input(true, false, false, false, false, false, held));
    }

    private CompoundTag flightData(ServerPlayer player) {
        var data = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, player.registryAccess());
        DragonChestplate.writePlayerData(player, data);
        return data.buildResult();
    }

    private int charge(ServerPlayer player) { return flightData(player).getIntOr("gv2DragonFlightCharge", 100); }
    private boolean locked(ServerPlayer player) { return flightData(player).getBooleanOr("gv2DragonFlightExhausted", false); }

    private void writeResult() throws Exception {
        Path work = Path.of(System.getProperty("gv2.beamWork", "."));
        Files.createDirectories(work);
        var result = new java.util.LinkedHashMap<String, Object>();
        result.put("status", checks.stream().allMatch(s -> s.endsWith(" PASS")) ? "PASS" : "FAIL");
        result.put("checks", checks);
        Files.writeString(work.resolve("dragon-flight-native.json"),
                new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(result));
    }
}
