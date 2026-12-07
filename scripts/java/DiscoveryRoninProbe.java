package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import eu.pb4.polymer.core.api.entity.PolymerEntity;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.*;
import java.nio.file.*;
import java.util.*;

/** Native inventory discovery, one-time player migration and persisted natural variant decisions. */
public final class DiscoveryRoninProbe implements ModInitializer {
    final List<String> checks = new ArrayList<>();
    final List<Entity> owned = new ArrayList<>();
    ServerLevel world;
    @Override public void onInitialize() { ServerLifecycleEvents.SERVER_STARTED.register(server -> {
        String error = "";
        try { world = server.overworld(); discovery(); ronin(); }
        catch (Throwable failure) { failure.printStackTrace(); error = failure.toString(); }
        finally {
            for (var entity : owned) {
                if (entity instanceof Enderman enderman && Ronin.state(enderman) != null) Ronin.state(enderman).close();
                if (PolymerEntity.get(entity) instanceof RoninPresentation presentation) presentation.close();
                entity.discard();
            }
        }
        try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(
                Map.of("status", error.isEmpty() ? "PASS" : "FAIL", "checks", checks, "error", error))); }
        catch (Exception failure) { throw new RuntimeException(failure); }
    }); }
    ServerPlayer player() {
        var player = new ServerPlayer(world.getServer(), world, new GameProfile(UUID.randomUUID(), "GV2Discovery"), ClientInformation.createDefault());
        owned.add(player); new ProbePackets(player); player.initInventoryMenu(); return player;
    }
    boolean learned(ServerPlayer player) { return player.getRecipeBook().contains(ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id("unloading_frame"))); }
    void grant(ServerPlayer player) { player.awardRecipes(List.of(world.recipeAccess().byKey(ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id("unloading_frame"))).orElseThrow())); }
    void obtain(ServerPlayer player, Item item) {
        var stack = new ItemStack(item); player.getInventory().add(stack);
        CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), new ItemStack(item));
    }
    void require(boolean value, String label) { if (!value) throw new AssertionError(label); checks.add(label); }
    void discovery() {
        var fresh = player(); StoryRecipeMigration.migrateOnce(fresh); CriteriaTriggers.TICK.trigger(fresh);
        require(!learned(fresh), "tick criteria no longer unlock unloading frame for a new player");
        obtain(fresh, Items.DIRT); obtain(fresh, Items.ITEM_FRAME);
        require(!learned(fresh), "unrelated item and an ordinary frame do not satisfy leather-or-hopper gate");
        for (var item : List.of(Items.LEATHER, Items.HOPPER)) {
            var nativePickup = player(); obtain(nativePickup, item);
            require(learned(nativePickup), "native inventory event unlocks frame from " + item);
            var held = player(); held.getInventory().add(new ItemStack(item));
            ((AttachmentTarget) held).setAttached(StoryRecipeMigration.MIGRATED, true);
            ((AttachmentTarget) held).setAttached(StoryRecipeMigration.DISCOVERY_MIGRATED, true);
            grant(held); StoryRecipeMigration.migrateOnce(held);
            require(learned(held), "independent migration retains old auto-unlock and awards discovery when already holding " + item);
            held.getInventory().clearContent(); StoryRecipeMigration.migrateOnce(held);
            require(learned(held), "later login without ingredient retains discovered recipe for " + item);
        }
        var old = player(); grant(old);
        ((AttachmentTarget) old).setAttached(StoryRecipeMigration.MIGRATED, true);
        ((AttachmentTarget) old).setAttached(StoryRecipeMigration.DISCOVERY_MIGRATED, true);
        StoryRecipeMigration.migrateOnce(old);
        require(!learned(old), "frame migration runs even when all prior discovery migrations were completed");
        obtain(old, Items.HOPPER); require(learned(old), "migrated player can discover the recipe through a later pickup");
        old.getInventory().clearContent();
        var data = save(old); var restored = player();
        restored.load(TagValueInput.create(ProblemReporter.DISCARDING, world.registryAccess(), data));
        StoryRecipeMigration.migrateOnce(restored);
        require(learned(restored), "recipe and new one-time migration survive native player NBT reload without ingredients");
        var completed = player(); grant(completed);
        var gate = world.getServer().getAdvancements().get(Govnoshevanie2.id("recipes/unloading_frame"));
        completed.getAdvancements().award(gate, "has_frame_material");
        StoryRecipeMigration.migrateOnce(completed);
        require(learned(completed), "completed native advancement preserves recipe during first migration without held ingredients");
        var lens = player(); lens.getInventory().add(new ItemStack(Content.TRANSFORMING_LENS));
        StoryRecipeMigration.migrateOnce(lens);
        require(lens.getRecipeBook().contains(ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id("reacting_spyglass"))),
                "shared migration still discovers the spyglass from a held lens");
    }
    CompoundTag save(Entity entity) {
        var out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, world.registryAccess());
        entity.saveWithoutId(out); return out.buildResult();
    }
    Enderman enderman(ServerLevel level, double distance, int roll) {
        var mob = EntityTypes.ENDERMAN.create(level, EntitySpawnReason.NATURAL); owned.add(mob);
        mob.setPos(distance, 80, 0); mob.getRandom().setSeed(seed(roll)); return mob;
    }
    static long seed(int roll) {
        for (long seed = 0; seed < 100_000; seed++) if (RandomSource.create(seed).nextInt(100) == roll) return seed;
        throw new AssertionError("no deterministic seed for roll " + roll);
    }
    void ronin() {
        var selected = enderman(world, 0, 0); Ronin.prepareTracking(selected);
        require(Ronin.isRonin(selected) && selected.getMaxHealth() == 240 && selected.getHealth() == 240 && selected.getTarget() == null,
                "native zero-percentile roll selects a neutral 240-HP Ronin at the origin");
        var ordinary = enderman(world, 0, 1); Ronin.prepareTracking(ordinary);
        require(!Ronin.isRonin(ordinary), "origin roll one remains ordinary: base threshold is one percent");
        ordinary.setPos(100_000, 80, 0); ordinary.getRandom().setSeed(seed(0)); Ronin.prepareTracking(ordinary);
        require(!Ronin.isRonin(ordinary), "a saved negative decision is not rerolled after moving or retracking");
        for (var level : List.of(world, world.getServer().getLevel(Level.NETHER), world.getServer().getLevel(Level.END))) {
            var within = enderman(level, 5000, 5); Ronin.prepareTracking(within);
            var outside = enderman(level, 5000, 6); Ronin.prepareTracking(outside);
            require(Ronin.isRonin(within) && !Ronin.isRonin(outside), "five-thousand-block threshold is six percent in " + level.dimension().identifier());
        }
        var farEnd = enderman(world.getServer().getLevel(Level.END), 100_000, 1); Ronin.prepareTracking(farEnd);
        require(Ronin.isRonin(farEnd), "End also scales Ronin probability with distance");
        selected.setHealth(61); var stored = save(selected);
        var restored = enderman(world, 0, 99); restored.load(TagValueInput.create(ProblemReporter.DISCARDING, world.registryAccess(), stored));
        Ronin.prepareTracking(restored);
        require(Ronin.isRonin(restored) && restored.getHealth() == 61 && restored.getMaxHealth() == 240,
                "native entity NBT reload preserves selection and current health");
        var forced = enderman(world, 0, 99); var tag = new CompoundTag(); Ronin.prepareSummon(tag);
        forced.load(TagValueInput.create(ProblemReporter.DISCARDING, world.registryAccess(), tag)); Ronin.prepareTracking(forced);
        require(Ronin.isRonin(forced) && forced.getMaxHealth() == 240, "explicit summon selection still bypasses random failure");
        var clone = enderman(world, 0, 99); var cloneTag = new CompoundTag(); Ronin.prepareCloneSummon(cloneTag);
        clone.load(TagValueInput.create(ProblemReporter.DISCARDING, world.registryAccess(), cloneTag)); Ronin.prepareTracking(clone);
        require(Ronin.isClone(clone) && Ronin.isRonin(clone) && clone.getMaxHealth() == 1, "clone selection and one-HP stats remain unchanged");
    }
}
