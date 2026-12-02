package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ChunkPos;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native damage-pipeline regression probe for steel armor projectile reduction. */
public final class SteelArmorProjectileProbe implements ModInitializer {
    private static final BlockPos BASE = new BlockPos(104, 230, 104);
    private static final ChunkPos CHUNK = new ChunkPos(BASE.getX() >> 4, BASE.getZ() >> 4);
    private static final float INCOMING = 20.0F;
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST,
            EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final String[] STEEL = {"steel_helmet", "steel_chestplate", "steel_leggings", "steel_boots"};
    private static final Item[] NETHERITE = {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE,
            Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS};
    private final List<Mob> fixtures = new ArrayList<>();
    private final List<Map<String, Object>> checks = new ArrayList<>();
    private final List<Pair> armorCounts = new ArrayList<>();
    private ServerLevel level;
    private Arrow arrow;
    private DamageSource projectile;
    private Pair protectedPair, genericPair, fallPair, heldPair;
    private int ticks, preparedAt;
    private boolean forcedBefore, prepared, done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            forcedBefore = level.getForceLoadedChunks().contains(CHUNK.pack());
            if (!forcedBefore) level.setChunkForced(CHUNK.x(), CHUNK.z(), true);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
        });
    }

    private void tick(MinecraftServer server) {
        if (done || level == null || ++ticks < 80) return;
        if (!level.areEntitiesLoaded(CHUNK.pack()) || !level.areEntitiesActuallyLoadedAndTicking(CHUNK)) {
            if (ticks > 280) finish(server, new AssertionError("fixture chunk did not become entity ticking"));
            return;
        }
        try {
            if (!prepared) { prepare(); prepared = true; preparedAt = ticks; return; }
            if (ticks - preparedAt < 2) return; // Let equipped test entities tick once.
            compare();
            finish(server, null);
        } catch (Throwable failure) { finish(server, failure); }
    }

    private void prepare() {
        arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.COMMAND);
        if (arrow == null) throw new AssertionError("native arrow fixture creation failed");
        arrow.setPos(BASE.getX() + .5, BASE.getY() + .5, BASE.getZ() + .5);
        projectile = level.damageSources().arrow(arrow, null);
        require(projectile.is(DamageTypes.ARROW) && projectile.is(DamageTypeTags.IS_PROJECTILE),
                "damage source is native arrow projectile damage");

        for (int count = 0; count <= 4; count++)
            armorCounts.add(pair(97.5 + count * 2.5, 97.5, count, false, false));
        protectedPair = pair(97.5, 101.5, 4, true, true);
        genericPair = pair(102.5, 101.5, 4, false, false);
        fallPair = pair(107.5, 101.5, 4, false, false);
        Mob emptyHand = mob(97.5, 107.5, 0, false);
        Mob heldSteel = mob(99.5, 107.5, 0, false);
        heldSteel.setItemSlot(EquipmentSlot.MAINHAND,
                new ItemStack(Content.STEEL_EQUIPMENT.get("steel_helmet")));
        heldPair = new Pair(emptyHand, heldSteel);
    }

    private void compare() {
        for (int count = 0; count <= 4; count++) {
            Pair pair = armorCounts.get(count);
            float vanilla = damage(pair.vanilla, projectile);
            float steel = damage(pair.steel, projectile);
            float expected = vanilla * (1.0F - .1F * count);
            requireClose("projectile steel pieces=" + count, steel, expected,
                    Map.of("netheriteDamage", vanilla, "steelDamage", steel, "expected", expected));
        }

        float protectedVanilla = damage(protectedPair.vanilla, projectile);
        float protectedSteel = damage(protectedPair.steel, projectile);
        requireClose("protection_iv_plus_resistance_then_steel", protectedSteel, protectedVanilla * .6F,
                Map.of("nativePostProtectionResistance", protectedVanilla, "steelDamage", protectedSteel));

        compareUnchanged("generic_damage_unchanged", genericPair, level.damageSources().generic());
        compareUnchanged("fall_damage_unchanged", fallPair, level.damageSources().fall());
        compareUnchanged("held_steel_armor_has_no_bonus", heldPair, projectile);
    }

    private Pair pair(double x, double z, int count, boolean protection, boolean resistance) {
        Mob vanilla = mob(x, z, count, false);
        Mob steel = mob(x + 1.1, z, count, true);
        if (protection) { enchantProtection(vanilla); enchantProtection(steel); }
        if (resistance) {
            vanilla.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 0));
            steel.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 0));
        }
        return new Pair(vanilla, steel);
    }

    private Mob mob(double x, double z, int armorCount, boolean steel) {
        Mob mob = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        if (mob == null) throw new AssertionError("native cow fixture creation failed");
        mob.setNoAi(true);
        mob.setNoGravity(true);
        mob.setPos(x, BASE.getY(), z);
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        mob.setHealth(1000);
        for (int i = 0; i < armorCount; i++) {
            Item item = steel ? Content.STEEL_EQUIPMENT.get(STEEL[i]) : NETHERITE[i];
            mob.setItemSlot(SLOTS[i], new ItemStack(item));
        }
        if (!level.addFreshEntity(mob)) throw new AssertionError("native cow fixture could not be added");
        fixtures.add(mob);
        return mob;
    }

    private void enchantProtection(Mob mob) {
        var enchantment = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.PROTECTION);
        for (EquipmentSlot slot : SLOTS) {
            ItemStack armor = mob.getItemBySlot(slot);
            if (armor.isEmpty()) continue;
            var enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            enchantments.set(enchantment, 4);
            armor.set(DataComponents.ENCHANTMENTS, enchantments.toImmutable());
        }
    }

    private float damage(Mob mob, DamageSource source) {
        float before = mob.getHealth();
        if (!mob.hurtServer(level, source, INCOMING))
            throw new AssertionError("native hurtServer rejected " + source);
        return before - mob.getHealth();
    }

    private void compareUnchanged(String name, Pair pair, DamageSource source) {
        float vanilla = damage(pair.vanilla, source);
        float steel = damage(pair.steel, source);
        requireClose(name, steel, vanilla, Map.of("netheriteDamage", vanilla, "steelDamage", steel));
    }

    private void requireClose(String name, float actual, float expected, Map<String, ?> values) {
        boolean passed = Math.abs(actual - expected) <= Math.max(.02F, Math.abs(expected) * .002F);
        var result = new LinkedHashMap<String, Object>();
        result.put("name", name); result.put("passed", passed); result.putAll(values);
        checks.add(result);
        if (!passed) throw new AssertionError(name + " failed: " + result);
    }

    private void require(boolean passed, String name) {
        requireClose(name, passed ? 1 : 0, 1, Map.of());
    }

    private void finish(MinecraftServer server, Throwable failure) {
        if (done) return;
        done = true;
        for (Mob mob : fixtures) mob.discard();
        fixtures.clear();
        if (arrow != null) arrow.discard();
        if (level != null && !forcedBefore && level.getForceLoadedChunks().contains(CHUNK.pack()))
            level.setChunkForced(CHUNK.x(), CHUNK.z(), false);
        var report = new LinkedHashMap<String, Object>();
        report.put("status", failure == null ? "PASS" : "FAIL");
        report.put("checks", checks);
        report.put("ticks", ticks);
        if (failure != null) report.put("error", failure.toString());
        try {
            Path work = Path.of(System.getProperty("gv2.beamWork", "."));
            Files.createDirectories(work);
            Files.writeString(work.resolve("steel-armor-projectile.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Throwable outputFailure) { outputFailure.printStackTrace(); }
        System.out.println("STEEL_ARMOR_PROJECTILE_PROBE " + report);
        if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false);
    }

    private record Pair(Mob vanilla, Mob steel) { }
}
