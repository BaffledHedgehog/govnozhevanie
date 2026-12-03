package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bounded native death, visual-equipment persistence and corpse-claim check. */
public final class CorpseEquipmentProbe implements ModInitializer {
    private static final List<EquipmentSlot> SLOTS = List.of(EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD);
    private final List<String> checks = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private boolean done;
    private int ticks;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            level = started.overworld();
        });
        ServerTickEvents.END_SERVER_TICK.register(ticking -> {
            if (ticking != server || done || ++ticks < 40) return;
            done = true;
            String status = "PASS";
            String error = null;
            try {
                run();
            } catch (Throwable failure) {
                status = "FAIL";
                error = failure.toString();
                failure.printStackTrace();
            } finally {
                try {
                    Path report = Path.of(System.getProperty("gv2.corpseEquipmentResult"));
                    Files.createDirectories(report.getParent());
                    var result = new java.util.LinkedHashMap<String, Object>();
                    result.put("status", status);
                    result.put("checks", checks);
                    if (error != null) result.put("error", error);
                    Files.writeString(report, new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
                } catch (Exception outputFailure) {
                    outputFailure.printStackTrace();
                }
                if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false);
            }
        });
    }

    private void run() throws Exception {
        GameProfile profile = new GameProfile(UUID.randomUUID(), "GV2CorpseEquip");
        ServerPlayer player = ProbeActors.create(level, profile);
        player.setHealth(20);
        player.setPos(.5, 80, .5);
        player.setItemSlot(EquipmentSlot.MAINHAND, named(Items.DIAMOND_SWORD, "visual sword"));
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
        player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
        player.getInventory().setItem(1, new ItemStack(Items.DIAMOND, 9));
        Map<Item, Integer> expectedLoot = Map.of(Items.DIAMOND, 9, Items.DIAMOND_SWORD, 1, Items.SHIELD, 1,
                Items.DIAMOND_BOOTS, 1, Items.DIAMOND_LEGGINGS, 1, Items.DIAMOND_CHESTPLATE, 1,
                Items.DIAMOND_HELMET, 1);

        player.setHealth(0);
        player.die(level.damageSources().generic());
        var records = PlayerCorpses.database().listForOwner(profile.id());
        require(records.size() == 1, "native player death creates one durable corpse");
        UUID corpseId = records.getFirst().id();
        CorpseStore.Entry entry = PlayerCorpses.database().get(corpseId).orElseThrow();
        require(count(entry.items()).equals(expectedLoot), "database loot contains vanilla death drops exactly once");
        require(entry.visuals().size() == SLOTS.size()
                        && ItemStack.isSameItemSameComponents(entry.visuals().get(0), named(Items.DIAMOND_SWORD, "visual sword"))
                        && entry.visuals().get(1).is(Items.SHIELD)
                        && entry.visuals().get(2).is(Items.DIAMOND_BOOTS)
                        && entry.visuals().get(3).is(Items.DIAMOND_LEGGINGS)
                        && entry.visuals().get(4).is(Items.DIAMOND_CHESTPLATE)
                        && entry.visuals().get(5).is(Items.DIAMOND_HELMET),
                "durable visual snapshot preserves main hand, offhand and all armor slots");
        require(itemEntities().isEmpty(), "death keeps actual loot in the store rather than the world");

        Mannequin corpse = (Mannequin) level.getEntity(corpseId);
        require(corpse != null && corpse.isPermanentlyInvulnerable(), "death creates protected mannequin handle");
        assertVisuals(corpse, entry.visuals(), "newly spawned corpse wears saved visual copies");
        corpse.kill(level);
        require(!corpse.isRemoved() && itemEntities().isEmpty(), "kill guard prevents corpse removal and visual drops");

        CorpseStore roundTrip = new CorpseStore(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("govnoshevanie2/corpses"), level.registryAccess());
        CorpseStore.Entry persisted = roundTrip.get(corpseId).orElseThrow();
        require(sameStacks(persisted.visuals(), entry.visuals()), "store reload preserves exact visual equipment components");

        UUID recoveryId = UUID.randomUUID();
        CorpseStore.Entry recoveryEntry = new CorpseStore.Entry(recoveryId, profile.id(), profile.name(),
                level.dimension().identifier(), new Vec3(2.5, 80, .5), System.currentTimeMillis(), 0,
                entry.items(), entry.profile(), Optional.of(GlobalPos.of(Level.OVERWORLD, new BlockPos(2, 80, 0))),
                persisted.visuals());
        PlayerCorpses.database().create(recoveryEntry);
        CorpseRecovery.add(recoveryEntry);
        PlayerCorpses.recoverHandle(recoveryId, level);
        Mannequin recovered = (Mannequin) level.getEntity(recoveryId);
        require(recovered != null, "recovery creates missing mannequin from its durable entry");
        assertVisuals(recovered, persisted.visuals(), "recovered corpse reapplies visual equipment");
        recovered.kill(level);
        require(!recovered.isRemoved() && itemEntities().isEmpty(), "recovered visual copies cannot be killed into item drops");

        player.setHealth(20);
        player.setPos(corpse.position());
        require(PlayerCorpses.collect(player, corpse), "normal corpse collection claims the durable loot");
        require(count(itemEntities().stream().map(ItemEntity::getItem).toList()).equals(expectedLoot),
                "claim releases only durable death loot, with no mannequin equipment duplication");
        require(PlayerCorpses.database().get(corpseId).isEmpty(), "claimed corpse entry is removed once");
        for (ItemEntity item : itemEntities()) item.discard();
        PlayerCorpses.database().claim(recoveryId);
        CorpseRecovery.remove(recoveryId);
        recovered.discard();
        player.discard();
    }

    private void assertVisuals(Mannequin mannequin, List<ItemStack> visuals, String message) {
        require(visuals.size() == SLOTS.size(), "visual slot list has six positions");
        for (int i = 0; i < SLOTS.size(); i++) {
            require(ItemStack.isSameItemSameComponents(mannequin.getItemBySlot(SLOTS.get(i)), visuals.get(i)),
                    message + ": " + SLOTS.get(i));
        }
    }

    private List<ItemEntity> itemEntities() {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(-8, 72, -8, 12, 88, 8));
    }

    private static ItemStack named(Item item, String name) {
        ItemStack stack = new ItemStack(item);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal(name));
        return stack;
    }

    private static Map<Item, Integer> count(List<ItemStack> stacks) {
        Map<Item, Integer> result = new HashMap<>();
        for (ItemStack stack : stacks) result.merge(stack.getItem(), stack.getCount(), Integer::sum);
        return result;
    }

    private static boolean sameStacks(List<ItemStack> first, List<ItemStack> second) {
        if (first.size() != second.size()) return false;
        for (int i = 0; i < first.size(); i++) {
            if (!ItemStack.isSameItemSameComponents(first.get(i), second.get(i))) return false;
        }
        return true;
    }

    private void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
        checks.add(message);
    }
}
