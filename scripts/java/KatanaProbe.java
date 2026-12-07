package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Console-only native coverage for the Ronin katana's item and dash contracts. */
public final class KatanaProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private final List<Entity> owned = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private ProbePlayer player;
    private Cow cow;
    private boolean forced, done;
    private long started;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s; level = s.overworld(); started = level.getGameTime();
            forced = level.getForceLoadedChunks().contains(0);
            if (!forced) level.setChunkForced(0, 0, true);
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (done || level == null || level.getGameTime() - started < 60) return;
            done = true;
            run();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (!done) finish(new AssertionError("server stopped before fixture ran")); });
    }

    private void run() {
        long originalTime = level.getGameTime();
        try {
            var profile = new GameProfile(UUID.randomUUID(), "GV2KatanaProbe");
            FakePlayer identity = ProbeActors.create(level, profile);
            identity.discard();
            player = new ProbePlayer(server, level, profile);
            new ProbePackets(player); player.initInventoryMenu(); player.setPos(8.5, 250, 8.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Content.RONIN_KATANA));

            var stack = player.getMainHandItem();
            require(stack.get(DataComponents.ATTRIBUTE_MODIFIERS).compute(Attributes.ATTACK_DAMAGE, 1, EquipmentSlot.MAINHAND) == 10,
                    "katana native main-hand attack damage is 10");
            require(Math.abs(stack.get(DataComponents.ATTRIBUTE_MODIFIERS).compute(Attributes.ATTACK_SPEED, 4, EquipmentSlot.MAINHAND) - 1.8) < 1E-6,
                    "katana native main-hand attack speed is 1.8");
            require(stack.is(ItemTags.SWORDS) && !stack.is(ItemTags.SPEARS), "katana keeps native sword tags and no spear tag");
            var polymer = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(stack,
                    ((net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider) player.connection).getPacketContext(), level.registryAccess());
            require(polymer.get(DataComponents.ITEM_MODEL).equals(Govnoshevanie2.id("ronin_katana")),
                    "Polymer wire item keeps the Ronin katana model");

            player.motion = Vec3.ZERO;
            player.setYRot(0); player.setXRot(0);
            require(KatanaDash.use(player, InteractionHand.MAIN_HAND).consumesAction(), "katana use accepts the first dash");
            Vec3 impulse = player.getDeltaMovement();
            require(impulse.length() > 1.99, "dash applies its native two-block impulse");
            require(KatanaDash.immune(player), "dash grants immediate invulnerability window");
            require(player.getCooldowns().isOnCooldown(stack), "dash starts native item cooldown");
            require(player.shouldDiscardFriction(), "dash disables friction during inertia");
            player.setDeltaMovement(Vec3.ZERO);
            require(KatanaDash.use(player, InteractionHand.MAIN_HAND).consumesAction()
                            && player.getDeltaMovement().equals(Vec3.ZERO),
                    "native item cooldown blocks a second impulse");

            checkSweepContact(0);
            checkCombatFilters();
            checkIntersectionGeometry();
            checkLoot();
            checkWeaponSource();

            ((net.minecraft.world.level.storage.ServerLevelData) level.getLevelData()).setGameTime(originalTime + 29);
            require(KatanaDash.immune(player), "dash remains immune through tick 29");
            float protectedHealth = player.getHealth();
            player.hurtServer(level,level.damageSources().generic(), 1);
            require(player.getHealth() == protectedHealth, "native damage event blocks player damage before tick 30");
            ((net.minecraft.world.level.storage.ServerLevelData) level.getLevelData()).setGameTime(originalTime + 30);
            require(!KatanaDash.immune(player), "dash immunity expires at tick 30");
            player.hurtServer(level,level.damageSources().generic(), 1);
            require(player.getHealth() < protectedHealth, "native player damage is accepted starting at tick 30");
            ((net.minecraft.world.level.storage.ServerLevelData) level.getLevelData()).setGameTime(originalTime + 39);
            KatanaDash.tick(player);
            require(player.shouldDiscardFriction(), "inertia friction remains disabled through tick 39");
            ((net.minecraft.world.level.storage.ServerLevelData) level.getLevelData()).setGameTime(originalTime + 40);
            KatanaDash.tick(player);
            require(!player.shouldDiscardFriction(), "inertia restores previous friction at tick 40");
            for(int i=0;i<160;i++)player.getCooldowns().tick();
            player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.RONIN_KATANA));
            player.getMainHandItem().enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS),5);
            player.setPos(8.5,250,8.5);player.motion=Vec3.ZERO;player.setYRot(0);player.setXRot(0);
            require(KatanaDash.use(player,InteractionHand.MAIN_HAND).consumesAction()&&KatanaDash.immune(player),"enchanted katana starts a fresh dash");
            checkSweepContact(3); // Native Sharpness V contributes three raw damage before the ability nerf.

        } catch (Throwable failure) {
            failure.printStackTrace(); failures.add(failure.toString());
        } finally {
            if (player != null) {
                ((net.minecraft.world.level.storage.ServerLevelData) level.getLevelData()).setGameTime(originalTime + 40);
                KatanaDash.tick(player);
            }
            ((net.minecraft.world.level.storage.ServerLevelData) level.getLevelData()).setGameTime(originalTime);
            finish(null);
        }
    }

    private void checkSweepContact(float enchantmentBonus) {
        player.setPos(8.5, 250, 8.5); player.motion = new Vec3(0, 0, 2);
        cow = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND); own(cow);
        cow.setPos(8.5, 250, 9.5); cow.setNoAi(true); cow.setNoGravity(true);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200); cow.setHealth(200);
        level.addFreshEntity(cow);
        double before = cow.getHealth();
        var kinetic = Items.NETHERITE_SPEAR.getDefaultInstance().get(DataComponents.KINETIC_WEAPON);
        float expected = ((float) player.getAttributeBaseValue(Attributes.ATTACK_DAMAGE)
                + (int) Math.floor(40 * kinetic.damageMultiplier()) + enchantmentBonus) * .4F;
        KatanaDash.moved(player);
        player.setPos(8.5, 250, 10.5);
        KatanaDash.moved(player);
        require(Math.abs(before-cow.getHealth()-expected)<1E-4, "dash contact including enchantment bonus is exactly forty percent of the original hit: bonus="+enchantmentBonus);
        cow.discard();
    }

    private void checkCombatFilters() {
        var item = EntityTypes.ITEM.create(level, EntitySpawnReason.COMMAND); own(item);
        var stand = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.COMMAND); own(stand);
        require(!KatanaDash.combatTarget(item) && !KatanaDash.combatTarget(stand), "dash combat filter excludes item entities and armor stands");
        require(KatanaDash.combatTarget(player) && KatanaDash.combatTarget(cow), "dash combat filter includes players and mobs");
    }

    private void checkIntersectionGeometry() {
        var body = new AABB(-.3, 0, -.3, .3, 1.8, .3).move(0,0,2);
        require(KatanaDash.intersects(body, Vec3.ZERO, new Vec3(0, 0, 2), new AABB(-.2, 0, .8, .2, 1, 1.2)),
                "swept player body intersects a target along the movement segment");
        require(!KatanaDash.intersects(body, Vec3.ZERO, new Vec3(0, 0, 2), new AABB(.31, 0, .8, .8, 1, 1.2)),
                "swept body rejects a target outside expanded horizontal bounds");
        require(!KatanaDash.intersects(body.move(2,0,0), Vec3.ZERO, new Vec3(2, 0, 2), new AABB(-.2,.5,1.8,.2,1.3,2.2)),
                "swept-body narrow phase rejects an AABB corner outside the diagonal path");
    }

    private void checkLoot() {
        var enderman = EntityTypes.ENDERMAN.create(level, EntitySpawnReason.COMMAND); own(enderman);
        var table = server.reloadableRegistries().getLootTable(Ronin.LOOT);
        var params = new LootParams.Builder(level)
                .withParameter(LootContextParams.THIS_ENTITY, enderman)
                .withParameter(LootContextParams.ORIGIN, enderman.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, level.damageSources().playerAttack(player))
                .withParameter(LootContextParams.ATTACKING_ENTITY, player)
                .withParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, player)
                .withParameter(LootContextParams.LAST_DAMAGE_PLAYER, player)
                .create(LootContextParamSets.ENTITY);
        var looting = new ItemStack(Items.DIAMOND_SWORD);
        looting.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.LOOTING),3);
        player.setItemInHand(InteractionHand.MAIN_HAND, looting);
        for (int i = 0; i < 128; i++) {
            var drops = table.getRandomItems(params, i + 1L);
            int count = drops.stream().filter(drop -> drop.is(Content.RONIN_KATANA)).mapToInt(ItemStack::getCount).sum();
            require(count == 1, "Ronin loot seed " + i + " drops exactly one katana with Looting III");
        }
    }

    private void checkWeaponSource() {
        var wand = new ItemStack(Content.BLOOD_WAND);
        DamageSource source = BloodWandItem.damageSource(player, wand);
        var attack = KatanaDash.attack(player);
        require(attack == null, "katana contact scope is absent outside an actual contact callback");
        require(ItemStack.matches(source.getWeaponItem(), wand),
                "blood wand damage source preserves its originating weapon stack");
        require(source.typeHolder().is(net.minecraft.resources.ResourceKey.create(Registries.DAMAGE_TYPE,
                        Govnoshevanie2.id("crimson_blood_arrow"))),
                "blood wand damage source preserves its custom damage type");
    }

    private void own(Entity entity) { owned.add(entity); }
    private void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
        checks.add(label);
    }
    private void finish(Throwable failure) {
        if (failure != null) failures.add(failure.toString());
        if (player != null) player.discard();
        for (Entity entity : owned) if (entity != null && !entity.isRemoved()) entity.discard();
        if (level != null && !forced && level.getForceLoadedChunks().contains(0)) level.setChunkForced(0, 0, false);
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(
                    Map.of("status", failures.isEmpty() ? "PASS" : "FAIL", "checks", checks, "failures", failures)));
        } catch (Exception error) { throw new RuntimeException(error); }
    }

    private static final class ProbePlayer extends ServerPlayer {
        Vec3 motion = Vec3.ZERO;
        ProbePlayer(MinecraftServer server, ServerLevel level, GameProfile profile) {
            super(server, level, profile, ClientInformation.createDefault());
            getAbilities().invulnerable = false;
        }
        @Override public Vec3 getKnownSpeed() { return motion; }
        @Override public Vec3 getKnownMovement() { return motion; }
        @Override public boolean isInvulnerableTo(ServerLevel level, DamageSource source) { return false; }
    }
}
