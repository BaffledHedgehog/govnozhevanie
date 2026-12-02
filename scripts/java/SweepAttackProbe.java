package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import dev.govnoshevanie2.sweepprobe.mixin.SweepAttackProbeTickerAccess;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Bounded native Player.attack regression checks; writes console and JSON only. */
public final class SweepAttackProbe implements ModInitializer {
    private static final BlockPos BASE = new BlockPos(104, 230, 104);
    private static final long CHUNK = ChunkPos.containing(BASE).pack();
    private static final Path REPORT = Path.of(System.getProperty("gv2.sweepAttackResult", "sweep-attack.json"));
    private final LinkedHashMap<String, Boolean> checks = new LinkedHashMap<>();
    private final List<Mob> mobs = new ArrayList<>();
    private final LinkedHashMap<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private Player actor;
    private ServerLevel level;
    private boolean addedForce;
    private boolean done;
    private int ticks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            if (!level.getForceLoadedChunks().contains(CHUNK)) {
                level.setChunkForced(BASE.getX() >> 4, BASE.getZ() >> 4, true);
                addedForce = true;
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server) {
        if (done || level == null || ++ticks < 80) return;
        if (!level.areEntitiesLoaded(CHUNK) || !level.areEntitiesActuallyLoadedAndTicking(ChunkPos.unpack(CHUNK))) {
            if (ticks > 200) finish(server, new AssertionError("sweep fixture chunk did not become entity ticking"));
            return;
        }
        Throwable failure = null;
        try {
            runCases(level);
        } catch (Throwable problem) {
            failure = problem;
            problem.printStackTrace();
        }
        finish(server, failure);
    }

    private void runCases(ServerLevel level) {
        equipmentTags(level);
        for (int x = -2; x <= 4; x++) for (int z = -1; z <= 4; z++) {
            BlockPos floor = BASE.offset(x, -1, z);
            originals.put(floor, level.getBlockState(floor));
            require(level.getBlockState(floor).isAir(), "sweep fixture floor is clear at " + floor);
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
        }
        Player player = ProbeActors.create(level,
                new GameProfile(UUID.nameUUIDFromBytes("GV2SweepAttack".getBytes()), "GV2SweepAttack"));
        actor = player;
        player.setPos(BASE.getX() + .5, BASE.getY(), BASE.getZ() + .5);
        player.setYRot(0);
        player.setOnGround(true);
        player.setSprinting(false);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        player.tick();
        SweepAttackProbeTickerAccess ticker = (SweepAttackProbeTickerAccess)(Object)player;

        Mob lethal = target(level, 0, 2, 1);
        Mob lethalSplash = target(level, 1, 2, 20);
        fullStrength(ticker, player);
        float lethalSplashBefore = lethalSplash.getHealth();
        player.attack(lethal);
        checks.put("one_hit_primary_still_sweeps", !lethal.isAlive() && lethalSplash.getHealth() < lethalSplashBefore);
        require(checks.get("one_hit_primary_still_sweeps"), "fully charged native sword sweep hits neighbors after a lethal primary hit");
        discard(lethal, lethalSplash);

        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new ItemStack(BuiltInRegistries.ITEM.getValue(Govnoshevanie2.id("steel_sword"))));
        player.tick();
        player.setOnGround(true);
        player.fallDistance = 0;
        player.setDeltaMovement(Vec3.ZERO);
        player.setSprinting(false);
        Mob steelLethal = target(level, 0, 2, 1);
        Mob steelLethalSplash = target(level, 1, 2, 20);
        fullStrength(ticker, player);
        float steelSplashBefore = steelLethalSplash.getHealth();
        player.attack(steelLethal);
        checks.put("one_hit_steel_sword_primary_still_sweeps", !steelLethal.isAlive()
                && steelLethalSplash.getHealth() < steelSplashBefore);
        require(checks.get("one_hit_steel_sword_primary_still_sweeps"),
                "grounded, stationary steel sword kill still runs native sweep eligibility");
        discard(steelLethal, steelLethalSplash);

        Mob endermanLethal = enderman(level, 0, 2, 1);
        Mob endermanLowSplash = enderman(level, 1, 2, 1);
        Mob endermanNormalSplash = enderman(level, -1, 2, 40);
        fullStrength(ticker, player);
        float lowEndermanBefore = endermanLowSplash.getHealth();
        float normalEndermanBefore = endermanNormalSplash.getHealth();
        player.attack(endermanLethal);
        checks.put("one_hit_steel_sword_enderman_sweeps_both_neighbors", !endermanLethal.isAlive()
                && !endermanLowSplash.isAlive()
                && endermanNormalSplash.getHealth() < normalEndermanBefore);
        require(checks.get("one_hit_steel_sword_enderman_sweeps_both_neighbors"),
                "one-hit steel sword attack sweeps both low-health and normal Endermen");
        discard(endermanLethal, endermanLowSplash, endermanNormalSplash);

        Mob criticalEnderman = enderman(level, 0, 2, 1);
        Mob criticalEndermanLeft = enderman(level, 1, 2, 100);
        Mob criticalEndermanRight = enderman(level, -1, 2, 100);
        player.setOnGround(false);
        player.fallDistance = 1;
        player.setDeltaMovement(0, -.1, 0);
        fullStrength(ticker, player);
        float criticalLeftBefore = criticalEndermanLeft.getHealth();
        float criticalRightBefore = criticalEndermanRight.getHealth();
        player.attack(criticalEnderman);
        checks.put("critical_steel_sword_enderman_hit_does_not_sweep",
                !criticalEnderman.isAlive()
                        && criticalEndermanLeft.getHealth() == criticalLeftBefore
                        && criticalEndermanRight.getHealth() == criticalRightBefore);
        require(checks.get("critical_steel_sword_enderman_hit_does_not_sweep"),
                "critical hit on Enderman does not sweep nearby Endermen");
        discard(criticalEnderman, criticalEndermanLeft, criticalEndermanRight);

        player.setOnGround(true);
        player.fallDistance = 0;
        player.setDeltaMovement(Vec3.ZERO);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        player.tick();
        player.setOnGround(true);
        player.fallDistance = 0;
        player.setDeltaMovement(Vec3.ZERO);
        fullStrength(ticker, player);

        Mob ordinary = target(level, 0, 2, 30);
        Mob ordinarySplash = target(level, 1, 2, 30);
        fullStrength(ticker, player);
        float ordinaryBefore = ordinary.getHealth(), ordinarySplashBefore = ordinarySplash.getHealth();
        player.attack(ordinary);
        float ordinaryPrimaryDamage = ordinaryBefore - ordinary.getHealth();
        float ordinarySweepDamage = ordinarySplashBefore - ordinarySplash.getHealth();
        checks.put("nonlethal_primary_and_sweep_damage", ordinaryPrimaryDamage > 0 && ordinarySweepDamage > 0);
        require(checks.get("nonlethal_primary_and_sweep_damage"), "ordinary native attack damages primary and nearby target");
        discard(ordinary, ordinarySplash);

        Mob critical = target(level, 0, 2, 40);
        Mob criticalSplash = target(level, 1, 2, 40);
        player.setOnGround(false);
        player.fallDistance = 1.0;
        player.setDeltaMovement(0, -.1, 0);
        fullStrength(ticker, player);
        float criticalBefore = critical.getHealth(), criticalSplashBefore = criticalSplash.getHealth();
        player.attack(critical);
        float criticalDamage = criticalBefore - critical.getHealth();
        checks.put("critical_does_not_sweep", criticalSplash.getHealth() == criticalSplashBefore
                && criticalDamage > ordinaryPrimaryDamage);
        require(checks.get("critical_does_not_sweep"), "critical native hit is stronger and does not trigger a sweep");
        discard(critical, criticalSplash);

        player.setOnGround(true);
        player.fallDistance = 0;
        player.setDeltaMovement(Vec3.ZERO);
        player.setSprinting(true);
        Mob sprintPrimary = target(level, 0, 2, 40);
        Mob sprintSplash = target(level, 1, 2, 40);
        fullStrength(ticker, player);
        float sprintBefore = sprintSplash.getHealth();
        player.attack(sprintPrimary);
        checks.put("sprinting_full_strength_suppresses_sweep", sprintSplash.getHealth() == sprintBefore);
        require(checks.get("sprinting_full_strength_suppresses_sweep"), "fully charged sprint attack does not sweep");
        discard(sprintPrimary, sprintSplash);
        player.setSprinting(false);

        Mob cooldownPrimary = target(level, 0, 2, 40);
        Mob cooldownSplash = target(level, 1, 2, 40);
        ticker.gv2$setAttackStrengthTicker(Math.max(0, (int)(player.getCurrentItemAttackStrengthDelay() * .45F)));
        float cooldownBefore = cooldownSplash.getHealth();
        float cooldownPrimaryBefore = cooldownPrimary.getHealth();
        player.attack(cooldownPrimary);
        float cooldownPrimaryDamage = cooldownPrimaryBefore - cooldownPrimary.getHealth();
        checks.put("cooldown_damage_and_sweep_threshold", cooldownSplash.getHealth() == cooldownBefore
                && cooldownPrimaryDamage > 0 && cooldownPrimaryDamage < ordinaryPrimaryDamage);
        require(checks.get("cooldown_damage_and_sweep_threshold"), "undercharged hit has reduced damage and no sweep");
        discard(cooldownPrimary, cooldownSplash);

        Mob armorPrimary = target(level, 0, 2, 40);
        Mob armorSplash = target(level, 1, 2, 40);
        armorSplash.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        armorSplash.tick(); // Apply the native equipment attribute modifiers.
        fullStrength(ticker, player);
        float armoredBefore = armorSplash.getHealth();
        player.attack(armorPrimary);
        float armoredSweepDamage = armoredBefore - armorSplash.getHealth();
        checks.put("sweep_damage_uses_native_armor", armoredSweepDamage > 0 && armoredSweepDamage < ordinarySweepDamage);
        require(checks.get("sweep_damage_uses_native_armor"), "sweep splash respects the nearby entity's armor");
        discard(armorPrimary, armorSplash);
        player.discard();
        actor = null;
    }

    private Mob target(ServerLevel level, int xOffset, int zOffset, float health) {
        Mob mob = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        if (mob == null) throw new AssertionError("could not create cow fixture");
        mob.setNoAi(true);
        mob.setPos(BASE.getX() + .5 + xOffset, BASE.getY(), BASE.getZ() + zOffset + .5);
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        mob.getAttribute(Attributes.ARMOR).setBaseValue(0);
        mob.setHealth(health);
        if (!level.addFreshEntity(mob)) throw new AssertionError("could not add cow fixture");
        mobs.add(mob);
        return mob;
    }

    private Mob enderman(ServerLevel level, int xOffset, int zOffset, float health) {
        Mob mob = EntityTypes.ENDERMAN.create(level, EntitySpawnReason.COMMAND);
        if (mob == null) throw new AssertionError("could not create Enderman fixture");
        mob.setNoAi(true);
        mob.setPos(BASE.getX() + .5 + xOffset, BASE.getY(), BASE.getZ() + zOffset + .5);
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        mob.getAttribute(Attributes.ARMOR).setBaseValue(0);
        mob.setHealth(health);
        if (!level.addFreshEntity(mob)) throw new AssertionError("could not add Enderman fixture");
        mobs.add(mob);
        return mob;
    }

    private static void fullStrength(SweepAttackProbeTickerAccess ticker, Player player) {
        ticker.gv2$setAttackStrengthTicker((int)Math.ceil(player.getCurrentItemAttackStrengthDelay()));
    }

    private void equipmentTags(ServerLevel level) {
        var categories = java.util.Map.ofEntries(
                java.util.Map.entry("steel_sword", "swords"), java.util.Map.entry("steel_axe", "axes"),
                java.util.Map.entry("steel_pickaxe", "pickaxes"), java.util.Map.entry("steel_shovel", "shovels"),
                java.util.Map.entry("steel_hoe", "hoes"), java.util.Map.entry("steel_spear", "spears"),
                java.util.Map.entry("steel_helmet", "head_armor"), java.util.Map.entry("steel_chestplate", "chest_armor"),
                java.util.Map.entry("steel_leggings", "leg_armor"), java.util.Map.entry("steel_boots", "foot_armor"),
                java.util.Map.entry("dragon_chestplate", "chest_armor"));
        for (var entry : categories.entrySet()) {
            var stack = new ItemStack(BuiltInRegistries.ITEM.getValue(Govnoshevanie2.id(entry.getKey())));
            var tag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,
                    net.minecraft.resources.Identifier.withDefaultNamespace(entry.getValue()));
            require(stack.is(tag), entry.getKey() + " has native " + entry.getValue() + " category");
        }
        require(new ItemStack(BuiltInRegistries.ITEM.getValue(Govnoshevanie2.id("steel_pickaxe")))
                        .is(net.minecraft.tags.ItemTags.CLUSTER_MAX_HARVESTABLES), "steel pickaxe gives full native cluster yield");
        var enchantments = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        var wand = new ItemStack(Content.BLOOD_WAND);
        for (var key : java.util.List.of(net.minecraft.world.item.enchantment.Enchantments.POWER,
                net.minecraft.world.item.enchantment.Enchantments.FLAME, net.minecraft.world.item.enchantment.Enchantments.EFFICIENCY,
                net.minecraft.world.item.enchantment.Enchantments.UNBREAKING, net.minecraft.world.item.enchantment.Enchantments.MENDING,
                net.minecraft.world.item.enchantment.Enchantments.LOOTING, net.minecraft.world.item.enchantment.Enchantments.KNOCKBACK,
                net.minecraft.world.item.enchantment.Enchantments.VANISHING_CURSE))
            require(enchantments.getOrThrow(key).value().isSupportedItem(wand), "wand retains " + key.identifier());
        require(!enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.INFINITY).value().isSupportedItem(wand)
                        && !enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PUNCH).value().isSupportedItem(wand),
                "tag audit does not enable unrelated bow enchantments on the wand");
    }

    private void discard(Mob... group) { for (Mob mob : group) { mob.discard(); mobs.remove(mob); } }

    private void cleanup(ServerLevel level) {
        for (Mob mob : mobs) mob.discard();
        mobs.clear();
        if (actor != null) { actor.discard(); actor = null; }
        for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        originals.clear();
    }

    private void finish(MinecraftServer server, Throwable failure) {
        if (done) return;
        done = true;
        try {
            cleanup(level);
            if (addedForce && level.getForceLoadedChunks().contains(CHUNK))
                level.setChunkForced(BASE.getX() >> 4, BASE.getZ() >> 4, false);
            var report = new LinkedHashMap<String, Object>();
            report.put("status", failure == null ? "PASS" : "FAIL");
            report.put("checks", checks);
            report.put("ticks", ticks);
            if (failure != null) report.put("error", failure.toString());
            Files.createDirectories(REPORT.toAbsolutePath().getParent());
            Files.writeString(REPORT, new GsonBuilder().setPrettyPrinting().create().toJson(report));
            System.out.println("SWEEP_ATTACK_PROBE " + report);
        } catch (Throwable cleanupFailure) { cleanupFailure.printStackTrace(); }
        if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false);
    }

    private void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
        checks.put("fixture:" + checks.size(), true);
    }
}
