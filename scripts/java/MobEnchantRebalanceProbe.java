package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.*;
import java.nio.file.*;
import java.util.*;

/** Native generation, saved-mob migration, old loot containers and authoritative inventory snapshots. */
public final class MobEnchantRebalanceProbe implements ModInitializer {
    final List<String> checks = new ArrayList<>();
    final List<Entity> owned = new ArrayList<>();
    ServerLevel world; Holder<Enchantment> protection, unbreaking;
    ItemEntity ground; boolean done, awaitingGround, ownedForce; int ticks;
    @Override public void onInitialize() { ServerLifecycleEvents.SERVER_STARTED.register(server -> {
        String error = "";
        try {
            world = server.overworld(); protection = enchant(Enchantments.PROTECTION); unbreaking = enchant(Enchantments.UNBREAKING);
            fresh(); legacyMobs(); loot(); synchronization();
        } catch (Throwable failure) { failure.printStackTrace(); error = failure.toString(); }
        if (!error.isEmpty()) finish(error); else awaitingGround = true;
    });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || !awaitingGround) return;
            if (++ticks >= 2 && level(ground.getItem(), protection) == 28) {
                checks.add("actual forced-chunk tracking repairs loaded old dropped item before pickup"); finish("");
            } else if (ticks > 100) finish("loaded old dropped item was not repaired when chunk started tracking entities");
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done) finish("stopped early"); });
    }
    void finish(String error) {
        if (done) return; done = true; owned.forEach(Entity::discard);
        if (ownedForce) world.setChunkForced(2, 0, false);
        try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(Map.of("status", error.isEmpty() ? "PASS" : "FAIL", "checks", checks, "error", error))); }
        catch (Exception failure) { throw new RuntimeException(failure); }
    }
    Holder<Enchantment> enchant(net.minecraft.resources.ResourceKey<Enchantment> key) { return world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key); }
    Zombie zombie(ServerLevel level) { var mob = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND); owned.add(mob); return mob; }
    void fresh() {
        for (var level : List.of(world, world.getServer().getLevel(Level.NETHER))) {
            int checked = 0;
            for (double d : new double[]{1_000, 5_000, 10_000, 20_000, 50_000, 100_000, 160_000, 200_000, 500_000, 1_000_000, 2_000_000, 4_000_000, 8_000_000, 10_000_000, 20_000_000, 30_000_000}) {
                var mob = zombie(level); mob.setPos(d, 80, 0); mob.getRandom().setSeed(7103);
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
                MobEquipmentScaling.captureSpawnDistance(mob); MobEquipmentScaling.initializeAtTracking(mob);
                for (var slot : EquipmentSlot.values()) {
                    var item = mob.getItemBySlot(slot); var enchants = item.get(DataComponents.ENCHANTMENTS);
                    if (enchants == null || enchants.isEmpty()) continue;
                    requireSilent(MobGearEnchantments.isCurrent(item) && MobGearEnchantments.originDistance(item) == d, "new gear needs durable provenance");
                    for (var entry : enchants.entrySet()) {
                        requireSilent(entry.getIntValue() <= 1000, "native generated level exceeds cap");
                        if (d > 10_000) requireSilent(entry.getIntValue() == MobGearEnchantments.level(entry.getKey(), d, MobEquipmentScaling.persistedLevelRoll(mob)), "native generation differs from linear curve");
                        checked++;
                    }
                }
                var before = mob.getItemBySlot(EquipmentSlot.HEAD).copy(); MobEquipmentScaling.initializeAtTracking(mob);
                requireSilent(ItemStack.matches(before, mob.getItemBySlot(EquipmentSlot.HEAD)), "new mob retracking changes gear");
            }
            require(checked > 100, "native generated enchantments and provenance across 16 distances in " + level.dimension().identifier() + ": " + checked);
        }
    }
    void legacyMobs() {
        for (int roll : new int[]{0, 5_000, 10_000}) {
            var mob = oldMob(world, 160_000, roll); mob.setPos(20, 80, 0);
            var helmet = oldHelmet(MobGearEnchantments.legacyLevel(160_000, 4, roll));
            helmet.enchant(unbreaking, 2); helmet.setDamageValue(123); helmet.set(DataComponents.CUSTOM_NAME, Component.literal("kept name"));
            CustomData.update(DataComponents.CUSTOM_DATA, helmet, tag -> tag.putInt("keep", 77));
            mob.setItemSlot(EquipmentSlot.HEAD, helmet);
            var given = new ItemStack(Items.DIAMOND_BOOTS); given.enchant(protection, 9_000);
            mob.setItemSlot(EquipmentSlot.FEET, given); mob.setGuaranteedDrop(EquipmentSlot.FEET);
            MobEquipmentScaling.initializeAtTracking(mob);
            require(level(helmet, protection) == 22 + roll / 1000 && level(helmet, unbreaking) == 2, "old mob uses saved 160k distance/roll, preserves unmatched enchantment");
            require(helmet.getDamageValue() == 123 && helmet.getHoverName().getString().equals("kept name")
                    && helmet.get(DataComponents.CUSTOM_DATA).copyTag().getIntOr("keep", 0) == 77, "mob repair preserves damage, name and unrelated custom data");
            require(level(given, protection) == 9_000, "guaranteed player-supplied equipment remains protected on mob");
            var snapshot = helmet.copy(); MobEquipmentScaling.initializeAtTracking(mob);
            require(ItemStack.matches(snapshot, helmet), "mob exact repair runs only once");
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, world.registryAccess()); mob.saveWithoutId(output);
            var reloaded = zombie(world); reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, world.registryAccess(), output.buildResult()));
            MobEquipmentScaling.initializeAtTracking(reloaded);
            require(ItemStack.matches(snapshot, reloaded.getItemBySlot(EquipmentSlot.HEAD)), "saved migration/provenance survive native entity reload");
        }
        var end = oldMob(world.getServer().getLevel(Level.END), 160_000, 10_000);
        end.setItemSlot(EquipmentSlot.HEAD, oldHelmet(1361)); MobEquipmentScaling.initializeAtTracking(end);
        require(level(end.getItemBySlot(EquipmentSlot.HEAD), protection) == 1361, "End mobs remain outside distance scaling");
        var absent = oldMob(world, 160_000, 5_000); var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, world.registryAccess()); absent.saveWithoutId(output);
        var tag = output.buildResult(); tag.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY).remove("govnoshevanie2:distance_mob_spawn_distance");
        absent.load(TagValueInput.create(ProblemReporter.DISCARDING, world.registryAccess(), tag)); absent.setItemSlot(EquipmentSlot.HEAD, oldHelmet(1361));
        MobEquipmentScaling.initializeAtTracking(absent);
        require(level(absent.getItemBySlot(EquipmentSlot.HEAD), protection) == 1361, "missing spawn provenance never fabricates an exact mob distance");
    }
    Zombie oldMob(ServerLevel level, double distance, int roll) {
        var mob = zombie(level); var tag = new CompoundTag(); var attachments = new CompoundTag();
        attachments.putBoolean("govnoshevanie2:distance_mob_equipment_processed", true);
        attachments.putDouble("govnoshevanie2:distance_mob_spawn_distance", distance);
        attachments.putInt("govnoshevanie2:distance_mob_level_roll", roll); tag.put(AttachmentTarget.NBT_ATTACHMENT_KEY, attachments);
        mob.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag)); return mob;
    }
    void loot() {
        var ten = oldHelmet(10); var original = ten.copy();
        require(!LegacyLootEnchantments.repair(ten) && ItemStack.matches(ten, original), "X threshold is strictly greater than ten");
        var mixed = oldHelmet(11); mixed.enchant(unbreaking, 7); mixed.setDamageValue(57); mixed.set(DataComponents.CUSTOM_NAME, Component.literal("old loot"));
        require(LegacyLootEnchantments.repair(mixed) && level(mixed, protection) == 11 && level(mixed, unbreaking) == 7,
                "one enchant above X triggers average inverse repair of all enchantments on item");
        require(mixed.getDamageValue() == 57 && mixed.getHoverName().getString().equals("old loot"), "loose repair preserves item damage/name");
        original = mixed.copy(); require(!LegacyLootEnchantments.repair(mixed) && ItemStack.matches(original, mixed), "loose repair marker prevents repeated shrinking");
        var extreme = oldHelmet(1_000_000); LegacyLootEnchantments.repair(extreme);
        require(level(extreme, protection) == 1000, "extreme legacy loot is capped at 1000");
        var current = oldHelmet(674); MobGearEnchantments.mark(current, 20_000_000); original = current.copy();
        require(!LegacyLootEnchantments.repair(current) && ItemStack.matches(current, original), "current legitimate high-level gear is never treated as old loot");
        double mean = 0;
        for (int roll = 0; roll <= 10_000; roll++) mean += MobGearEnchantments.legacyLevel(1_000_000, 4, roll);
        mean /= 10_001;
        require(Math.abs(MobGearEnchantments.inferLegacyDistance((int) Math.round(mean), 4) - 1_000_000) < 100,
                "inverse agrees with actual average over all 10001 old rolls");
        var book = new ItemStack(Items.ENCHANTED_BOOK, 5); var stored = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY); stored.set(protection, 1000);
        book.set(DataComponents.STORED_ENCHANTMENTS, stored.toImmutable()); LegacyLootEnchantments.repair(book);
        require(book.getCount() == 5 && book.get(DataComponents.STORED_ENCHANTMENTS).getLevel(protection) == 28,
                "stored enchantments are repaired without consuming stacked books");
        var carrier = new ItemStack(Content.PACKAGER);
        carrier.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(ItemStack.EMPTY, oldHelmet(1000), new ItemStack(Items.DIAMOND, 7))));
        var untouchedCopy = carrier.copy(); LegacyLootEnchantments.repair(carrier);
        var contents = carrier.get(DataComponents.CONTAINER).itemCopies().toList();
        require(contents.size() == 3 && contents.get(0).isEmpty() && level(contents.get(1), protection) == 28 && contents.get(2).getCount() == 7,
                "nested native container retains empty slots, counts and unrelated items");
        require(level(untouchedCopy.get(DataComponents.CONTAINER).itemCopies().toList().get(1), protection) == 1000,
                "immutable container templates are not mutated through shared copies");
        var bundle = new ItemStack(Items.BUNDLE); var editor = new BundleContents(List.of(ItemStackTemplate.fromStack(oldHelmet(1000)))).asMutable();
        editor.toggleSelectedItem(0); bundle.set(DataComponents.BUNDLE_CONTENTS, editor.toImmutable()); LegacyLootEnchantments.repair(bundle);
        require(bundle.get(DataComponents.BUNDLE_CONTENTS).getSelectedItemIndex() == 0
                && level(bundle.get(DataComponents.BUNDLE_CONTENTS).itemCopies().findFirst().orElseThrow(), protection) == 28,
                "native bundle repair keeps selected item and contents");
    }
    void synchronization() {
        var profile = new GameProfile(UUID.randomUUID(), "GV2EnchantRepair"); ProbeActors.create(world, profile);
        var player = new ServerPlayer(world.getServer(), world, profile, ClientInformation.createDefault()); owned.add(player);
        var packets = new ProbePackets(player); player.initInventoryMenu(); player.setGameMode(GameType.SURVIVAL);
        player.getInventory().setItem(9, oldHelmet(1000)); packets.sent.clear(); player.inventoryMenu.broadcastChanges();
        require(level(player.getInventory().getItem(9), protection) == 28, "changed inventory slot is repaired authoritatively");
        require(packets.sent.stream().anyMatch(p -> p instanceof ClientboundContainerSetSlotPacket slot && slot.getItem().is(Items.NETHERITE_HELMET)
                && level(slot.getItem(), protection) == 28), "native slot packet contains repaired value");
        packets.sent.clear(); player.inventoryMenu.broadcastChanges();
        require(packets.sent.stream().noneMatch(p -> p instanceof ClientboundContainerSetSlotPacket), "native remote slot cache stays synchronized after repair");
        player.inventoryMenu.setCarried(oldHelmet(1000)); require(level(player.inventoryMenu.getCarried(), protection) == 28, "cursor is repaired before use or client sync");
        player.inventoryMenu.setCarried(ItemStack.EMPTY);
        player.getEnderChestInventory().setItem(0, oldHelmet(1000)); LegacyLootEnchantments.repairPlayer(player);
        require(level(player.getEnderChestInventory().getItem(0), protection) == 28, "login repair includes private ender chest inventory");
        var anvil = new AnvilMenu(31, player.getInventory(), ContainerLevelAccess.NULL); anvil.addSlotListener(new ContainerListener() {
            public void slotChanged(AbstractContainerMenu menu, int slot, ItemStack stack) {}
            public void dataChanged(AbstractContainerMenu menu, int slot, int value) {}
        });
        var blade = new ItemStack(Items.IRON_SWORD); blade.setDamageValue(100); blade.enchant(enchant(Enchantments.SHARPNESS), 1000);
        anvil.getSlot(0).set(blade); anvil.getSlot(1).set(new ItemStack(Items.IRON_INGOT)); anvil.broadcastChanges();
        require(level(anvil.getSlot(0).getItem(), enchant(Enchantments.SHARPNESS)) == 28
                && level(anvil.getSlot(2).getItem(), enchant(Enchantments.SHARPNESS)) == 28, "anvil recomputes its output from repaired input without stale enchantments");
        world.getChunk(2, 0);
        ownedForce = !world.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(2, 0));
        if (ownedForce) world.setChunkForced(2, 0, true);
        ground = new ItemEntity(world, 33.5, 250, 1.5, oldHelmet(1000)); owned.add(ground); world.addFreshEntity(ground);
    }
    ItemStack oldHelmet(int amount) { var item = new ItemStack(Items.NETHERITE_HELMET); item.enchant(protection, amount); return item; }
    int level(ItemStack item, Holder<Enchantment> enchant) { var data = item.get(DataComponents.ENCHANTMENTS); return data == null ? 0 : data.getLevel(enchant); }
    void require(boolean valid, String label) { requireSilent(valid, label); checks.add(label); }
    void requireSilent(boolean valid, String label) { if (!valid) throw new AssertionError(label); }
}
