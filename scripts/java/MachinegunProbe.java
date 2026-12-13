package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Console-only native loading, timing, spread, and damage fixture for Machinegun. */
public final class MachinegunProbe implements ModInitializer {
    private ServerLevel level;
    private ServerPlayer shooter;
    private Cow target;
    private Cow ordinaryTarget;
    private AbstractArrow damageArrow,ordinaryArrow;
    private boolean forced, done;
    private int ticks;
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private final List<Long> shotTicks = new ArrayList<>();
    private final List<Vec3> shotDirections = new ArrayList<>();

    @Override public void onInitialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (world == level && entity instanceof AbstractArrow arrow
                    && arrow.entityTags().contains(Machinegun.ARROW_TAG)) {
                shotTicks.add(world.getGameTime());
                shotDirections.add(arrow.getDeltaMovement().normalize());
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                level = server.overworld();
                long chunk = net.minecraft.world.level.ChunkPos.pack(0, 0);
                forced = !level.getForceLoadedChunks().contains(chunk);
                if (forced) level.setChunkForced(0, 0, true);
                level.getChunk(0, 0);
                shooter = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2Machinegun"));
                shooter.setGameMode(GameType.SURVIVAL);
                shooter.setPos(8.5, 250, 8.5);
                shooter.setYRot(0);
                shooter.setXRot(0);
                shooter.setNoGravity(true);
                level.getServer().getPlayerList().getPlayers().add(shooter);
                level.addNewPlayer(shooter);

                target = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
                if (target == null) throw new IllegalStateException("Could not create fixture target");
                target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100.0);
                target.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0);
                target.setHealth(100.0F);
                target.setNoAi(true);
                target.setNoGravity(true);
                target.setPos(8.5, 250.6, 11.5);
                level.addFreshEntity(target);
            } catch (Throwable error) {
                fail(error.toString());
                finish();
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || shooter == null) return;
            try {
                if (++ticks == 40) prepareAndFire();
                if (ticks == 41) {shooter.startUsingItem(InteractionHand.MAIN_HAND);require(!shooter.isUsingItem(),"charging is blocked while the native volley is still firing");}
                if (ticks == 75) {shooter.startUsingItem(InteractionHand.MAIN_HAND);require(shooter.isUsingItem(),"native charging resumes after the last arrow");shooter.stopUsingItem();}
                if (ticks == 85) verifyFirstDamage();
                if (ticks == 90) {verifyRepeatedDamage();finish();}
            } catch (Throwable error) {
                fail(error.toString());
                finish();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) {
                fail("server stopped before probe completion");
                finish();
            }
        });
    }

    private void verifyFirstDamage(){
        require(target.getHealth()<=58,"the volley delivers repeated full hits rather than only its first arrow");
        target.setHealth(100);
        damageArrow=(AbstractArrow)EntityTypes.ARROW.create(level,EntitySpawnReason.COMMAND);
        damageArrow.addTag(Machinegun.ARROW_TAG);
        require(target.hurtServer(level,level.damageSources().arrow(damageArrow,shooter),7),"tagged arrow first damage accepted");
        require(target.getHealth()==93 && target.hurtTime==4 && target.hurtDuration==4,"machinegun hit sets native hurt animation to four ticks");
        ordinaryTarget=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
        ordinaryTarget.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);ordinaryTarget.setHealth(100);
        ordinaryArrow=(AbstractArrow)EntityTypes.ARROW.create(level,EntitySpawnReason.COMMAND);
        // This detached control target is ticked explicitly, without world collisions.
        require(ordinaryTarget.hurtServer(level,level.damageSources().arrow(ordinaryArrow,shooter),7),"ordinary arrow first damage accepted");
        require(ordinaryTarget.hurtTime==10,"ordinary arrows retain native ten-tick hurt animation");
    }
    private void verifyRepeatedDamage(){
        require(target.hurtServer(level,level.damageSources().arrow(damageArrow,shooter),7)
                && target.getHealth()==86,"equal machinegun damage is accepted in full after five ticks");
        for(int i=0;i<5;i++)ordinaryTarget.baseTick();
        require(!ordinaryTarget.hurtServer(level,level.damageSources().arrow(ordinaryArrow,shooter),7)
                && ordinaryTarget.getHealth()==93,"ordinary equal arrow damage still respects the vanilla cooldown");
    }

    private void prepareAndFire() {
        var enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var machinegun = enchantments.getOrThrow(Content.MACHINEGUN);
        var crossbow = new ItemStack(Items.CROSSBOW);
        crossbow.enchant(machinegun, 4);
        int machinegunDuration = CrossbowItem.getChargeDuration(crossbow, shooter);
        var quick = crossbow.copy();
        quick.enchant(enchantments.getOrThrow(Enchantments.QUICK_CHARGE), 3);
        int combinedDuration = CrossbowItem.getChargeDuration(quick, shooter);
        var plain = new ItemStack(Items.CROSSBOW);
        int vanillaDuration = CrossbowItem.getChargeDuration(plain, shooter);
        require(vanillaDuration == 25 && machinegunDuration == 50,
                "Machinegun IV adds 25% of base charge time per level (25 -> 50 ticks)");
        require(combinedDuration < machinegunDuration,
                "Quick Charge still reduces Machinegun charging time through native effect composition");

        var rocketBow=crossbow.copy();
        shooter.getInventory().clearContent();
        shooter.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.FIREWORK_ROCKET,10));
        shooter.setItemInHand(InteractionHand.MAIN_HAND,rocketBow);
        rocketBow.use(level,shooter,InteractionHand.MAIN_HAND);
        rocketBow.getItem().onUseTick(level,shooter,rocketBow,rocketBow.getUseDuration(shooter)-machinegunDuration);
        var rockets=rocketBow.getOrDefault(net.minecraft.core.component.DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.EMPTY).itemCopies().toList();
        require(rockets.size()==1 && rockets.getFirst().is(Items.FIREWORK_ROCKET),"Machinegun adds arrows only and does not multiply firework ammunition (loaded="+rockets+")");
        shooter.stopUsingItem();

        crossbow.enchant(enchantments.getOrThrow(Enchantments.MULTISHOT), 1);
        shooter.getInventory().clearContent();
        shooter.getInventory().setItem(9,new ItemStack(Items.ARROW, 10));
        shooter.setItemInHand(InteractionHand.MAIN_HAND, crossbow);
        int ammoBefore = shooter.getInventory().countItem(Items.ARROW);
        crossbow.use(level, shooter, InteractionHand.MAIN_HAND);
        crossbow.getItem().onUseTick(level, shooter, crossbow, crossbow.getUseDuration(shooter) - machinegunDuration);
        var charged = crossbow.getOrDefault(net.minecraft.core.component.DataComponents.CHARGED_PROJECTILES,
                ChargedProjectiles.EMPTY).itemCopies().toList();
        require(charged.size() == 7, "Machinegun IV adds four arrows to native Multishot's three-shot load");
        require(shooter.getInventory().countItem(Items.ARROW) == ammoBefore - 1,
                "native ammo accounting consumes one arrow for the loaded volley");
        require(charged.stream().filter(s -> s.has(net.minecraft.core.component.DataComponents.INTANGIBLE_PROJECTILE)).count() == 6,
                "all native extra projectiles retain vanilla intangible-ammo semantics");

        CrossbowItem item = (CrossbowItem) crossbow.getItem();
        shooter.stopUsingItem();
        item.use(level, shooter, InteractionHand.MAIN_HAND);
        require(shotTicks.size() == 1, "first volley arrow spawns immediately");
        require(crossbow.getOrDefault(net.minecraft.core.component.DataComponents.CHARGED_PROJECTILES,
                ChargedProjectiles.EMPTY).isEmpty(), "native shooting consumes the charged list exactly once");
    }

    private void finish() {
        if (done) return;
        done = true;
        if (shooter != null) {
            level.getServer().getPlayerList().getPlayers().remove(shooter);
            shooter.discard();
        }
        if (target != null) target.discard();
        if (level != null && forced) level.setChunkForced(0, 0, false);
        if (!shotTicks.isEmpty()) {
            require(shotTicks.size() == 7, "native Multishot plus Machinegun IV spawns seven tagged arrows total");
            for (int i = 1; i < shotTicks.size(); i++)
                require(shotTicks.get(i) - shotTicks.get(i - 1) == 5,
                        "queued arrow " + i + " spawns exactly five ticks after its predecessor");
            Vec3 first = shotDirections.getFirst();
            for (int i = 1; i < shotDirections.size(); i++)
                require(first.dot(shotDirections.get(i)) > 0.996,
                        "projectile " + i + " keeps the same forward aim without the multishot fan");
            require(target == null || target.getHealth() < 100.0F,
                    "forward volley reaches and damages a stationary target");
        }
        try {
            var report = Map.of("status", failures.isEmpty() ? "PASS" : "FAIL",
                    "checks", checks, "failures", failures, "shotTicks", shotTicks);
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception error) { throw new RuntimeException(error); }
    }

    private void require(boolean passed, String message) {
        checks.add((passed ? "PASS " : "FAIL ") + message);
        if (!passed) failures.add(message);
    }
    private void fail(String message) { failures.add(message); }
}
