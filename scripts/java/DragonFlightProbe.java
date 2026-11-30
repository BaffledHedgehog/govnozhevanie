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
            actor.setOnGround(true);

            DragonChestplate.input(actor, true, false);
            check(!DragonChestplate.immuneToFall(actor), "jump held from ground does not start flight");
            actor.setOnGround(false);
            DragonChestplate.input(actor, true, true);
            check(!DragonChestplate.immuneToFall(actor), "ground-held jump remains non-triggering after takeoff");

            DragonChestplate.input(actor, false, true);
            DragonChestplate.input(actor, true, false);
            check(DragonChestplate.immuneToFall(actor), "fresh airborne jump edge starts fall-protected flight");

            TagValueOutput saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            actor.saveWithoutId(saved);
            CompoundTag snapshot = saved.buildResult();
            check(snapshot.getBooleanOr("gv2DragonFallImmune", false), "native player save persists fall protection");
            check(snapshot.getIntOr("gv2DragonFlightCharge", -1) == 100,
                    "native player save persists initial 100-tick charge");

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

            writeResult();
            System.out.println("GV2_DRAGON_FLIGHT_NATIVE " + (checks.stream().allMatch(s -> s.endsWith(" PASS")) ? "PASS" : "FAIL")
                    + " " + checks);
        } catch (Throwable failure) {
            checks.add("probe-exception FAIL " + failure);
            try { writeResult(); } catch (Exception ignored) { }
            System.out.println("GV2_DRAGON_FLIGHT_NATIVE FAIL " + failure);
            failure.printStackTrace();
        } finally {
            server.halt(false);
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
