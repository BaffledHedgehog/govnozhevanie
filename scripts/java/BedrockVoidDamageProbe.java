package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.gamerules.GameRules;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Real native damage pipeline, including void components in a single composite attack. */
public final class BedrockVoidDamageProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<ZombifiedPiglin> mobs = new ArrayList<>();
    private ServerLevel level;
    private int age;
    private boolean done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> level = server.overworld());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || ++age < 5) return;
            done = true;
            String error = "";
            try { run(); }
            catch (Throwable failure) { failure.printStackTrace(); error = failure.toString(); }
            finally {
                for (var mob : mobs) mob.discard();
                try {
                    Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                            new GsonBuilder().setPrettyPrinting().create().toJson(
                                    Map.of("status", error.isEmpty() ? "PASS" : "FAIL", "checks", checks, "error", error)));
                } catch (Exception failure) { throw new RuntimeException(failure); }
            }
        });
    }

    private void run() {
        var rules = level.getGameRules();
        boolean oldDrops = rules.get(GameRules.MOB_DROPS);
        var attacker = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2BedrockVoid"));
        boolean artifactsConfigured = false;
        rules.set(GameRules.MOB_DROPS, false, level.getServer());
        try {
            var marked = piglin(true);
            require(marked.getArmorValue() > 0, "bedrock piglin retains its native armor during damage checks");
            close(hit(marked, level.damageSources().generic(), 100), .001f,
                    "ordinary damage remains capped at 0.001 HP");
            close(hit(marked, level.damageSources().magic(), 100), .001f,
                    "armor-bypassing magic still obeys the cap");
            require(level.damageSources().fellOutOfWorld().is(DamageTypeTags.BYPASSES_INVULNERABILITY),
                    "native void source bypasses invulnerability");
            close(hit(marked, level.damageSources().fellOutOfWorld(), 4), 4,
                    "standalone void damage passes through in full");
            var plain = piglin(false);
            plain.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(0);
            close(hit(plain, level.damageSources().generic(), 2), 2,
                    "ordinary unarmored zombified piglin retains normal damage");

            ArtifactPassives.refresh(attacker, List.of(artifact("melee_magic", 100)), true);
            artifactsConfigured = true;
            var melee = level.damageSources().playerAttack(attacker);
            close(hit(marked, melee, 1), .001f, "non-void mixed melee damage shares one cap");

            ArtifactPassives.refresh(attacker,
                    List.of(artifact("melee_void", 4), artifact("melee_magic", 100)), true);
            close(hit(marked, melee, 1), 4.001f,
                    "mixed melee hit deals 4 void HP plus at most 0.001 non-void HP");

            ArtifactPassives.refresh(attacker,
                    List.of(artifact("ranged_void", 3), artifact("ranged_fall", 100)), true);
            close(hit(marked, level.damageSources().arrow(null, attacker), 1), 3.001f,
                    "mixed projectile hit deals 3 void HP plus at most 0.001 non-void HP");
            close(hit(marked, level.damageSources().generic(), 100), .001f,
                    "void component state does not leak into a later ordinary hit");

            var voidKilled = piglin(true);
            require(voidKilled.hurtServer(level, level.damageSources().fellOutOfWorld(), 30)
                            && voidKilled.isDeadOrDying(), "lethal void damage kills a bedrock piglin");
            var commandKilled = piglin(true);
            require(commandKilled.hurtServer(level, level.damageSources().genericKill(), 1000)
                            && commandKilled.isDeadOrDying(), "native kill damage also bypasses the cap");
            require(ArtifactCombat.current() == null, "composite attack state is cleared after all native hits");
        } finally {
            if (artifactsConfigured) ArtifactPassives.refresh(attacker, List.of(), false);
            attacker.discard();
            rules.set(GameRules.MOB_DROPS, oldDrops, level.getServer());
        }
    }

    private ZombifiedPiglin piglin(boolean marked) {
        var mob = EntityTypes.ZOMBIFIED_PIGLIN.create(level, EntitySpawnReason.COMMAND);
        if (mob == null) throw new AssertionError("native piglin creation failed");
        mobs.add(mob);
        mob.setPos(.5, 250, .5);
        if (marked) { BedrockZombifiedPiglin.markNatural(mob); BedrockZombifiedPiglin.prepareTracking(mob); }
        mob.setHealth(mob.getMaxHealth());
        return mob;
    }

    private float hit(ZombifiedPiglin mob, DamageSource source, float amount) {
        mob.setHealth(mob.getMaxHealth());
        mob.setAbsorptionAmount(0);
        mob.damageCooldownTime = 0;
        float before = mob.getHealth();
        require(mob.hurtServer(level, source, amount), "native hit accepted: " + source.typeHolder().unwrapKey().orElseThrow().identifier());
        return before - mob.getHealth();
    }

    private static ItemStack artifact(String stat, double amount) {
        var stack = ArtifactItems.create(4, 2381);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            var data = root.getCompoundOrEmpty("gv2_passive_artifact").copy();
            data.putInt("substats", 2);
            for (int i = 0; i < 3; i++) {
                data.putString("stat_" + i, i == 0 ? stat : i == 1 ? "max_health" : "protection");
                data.putDouble("base_" + i, i == 0 ? amount : 0);
                data.putBoolean("relative_" + i, false);
            }
            root.put("gv2_passive_artifact", data);
        });
        ArtifactItems.refresh(stack);
        return stack;
    }

    private void close(float actual, float expected, String message) {
        require(Math.abs(actual - expected) < .0002f, message + " (actual=" + actual + ", expected=" + expected + ")");
    }
    private void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks.add(message);
    }
}
