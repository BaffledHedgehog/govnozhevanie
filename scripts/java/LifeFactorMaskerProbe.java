package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Console-only native regression for entity-mounted life factor maskers. */
public final class LifeFactorMaskerProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<Entity> spawned = new ArrayList<>();
    private ServerLevel level;
    private ServerPlayer player;
    private boolean wasForced, done;
    private int ticks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            long key = ChunkPos.pack(0, 0);
            wasForced = level.getForceLoadedChunks().contains(key);
            if (!wasForced) level.setChunkForced(0, 0, true);
            level.getChunk(0, 0);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || ++ticks < 40) return;
            try { run(server); }
            catch (Throwable failure) {
                failure.printStackTrace();
                checks.add("FAIL: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
                finish(server);
            }
        });
    }

    private void run(MinecraftServer server) {
        player = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2MaskerProbe"));
        player.initInventoryMenu();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);

        var cow = creature(EntityTypes.COW, 8.5, 220, 8.5);
        var zombie = creature(EntityTypes.ZOMBIE, 10.5, 220, 8.5);
        var stand = creature(EntityTypes.ARMOR_STAND, 12.5, 220, 8.5);
        var maskedPlayer = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2MaskTarget"));
        spawned.add(maskedPlayer);
        check(cow instanceof LivingEntity && zombie instanceof LivingEntity && stand instanceof ArmorStand,
                "cow, hostile mob, and non-mob living entity fixtures added");

        var customMasker = new ItemStack(Content.LIFE_FACTOR_MASKER, 2);
        customMasker.set(DataComponents.CUSTOM_NAME, Component.literal("probe masker"));
        player.setItemInHand(InteractionHand.MAIN_HAND, customMasker);
        check(use(cow).consumesAction() && customMasker.getCount() == 1
                        && LifeFactorMaskers.isMasked(cow) && TelescopeVision.isHiddenFromLifeVision(cow),
                "survival use consumes one masker and hides the cow from life vision");
        check(!use(cow).consumesAction() && customMasker.getCount() == 1,
                "repeated use does not install or consume another masker");
        var nonMobMasker = new ItemStack(Content.LIFE_FACTOR_MASKER, 1);
        player.setItemInHand(InteractionHand.MAIN_HAND, nonMobMasker);
        check(use(stand).consumesAction() && nonMobMasker.isEmpty() && LifeFactorMaskers.isMasked(stand),
                "non-mob living armor stand accepts and consumes a masker");

        var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        cow.saveWithoutId(saved);
        var reloaded = EntityTypes.COW.create(level, EntitySpawnReason.LOAD);
        reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved.buildResult()));
        check(LifeFactorMaskers.isMasked(reloaded) && TelescopeVision.isHiddenFromLifeVision(reloaded),
                "installed masker persists through native entity save and load");
        reloaded.discard();

        maskedPlayer.getInventory().setItem(0, new ItemStack(Content.LIFE_FACTOR_MASKER));
        check(TelescopeVision.isHiddenFromLifeVision(maskedPlayer),
                "existing player inventory masker behavior remains active");
        var playerMasker = new ItemStack(Content.LIFE_FACTOR_MASKER, 1);
        player.setItemInHand(InteractionHand.MAIN_HAND, playerMasker);
        check(use(maskedPlayer).consumesAction() && playerMasker.isEmpty()
                        && TelescopeVision.isHiddenFromLifeVision(maskedPlayer),
                "entity-mounted masker also works on a player who has an inventory masker");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LODESTONE));
        player.setShiftKeyDown(true);
        try { check(use(maskedPlayer).consumesAction() && !LifeFactorMaskers.isMasked(maskedPlayer)
                        && TelescopeVision.isHiddenFromLifeVision(maskedPlayer),
                "removing player attachment preserves inventory-based masking"); }
        finally { player.setShiftKeyDown(false); }
        maskedPlayer.getInventory().clearContent();
        check(!TelescopeVision.isHiddenFromLifeVision(maskedPlayer),
                "player is visible again after both inventory and attached maskers are removed");
        player.getInventory().clearContent();

        var dragon = EntityTypes.ENDER_DRAGON.create(level, EntitySpawnReason.COMMAND);
        spawned.add(dragon);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Content.LIFE_FACTOR_MASKER));
        check(use(dragon.getSubEntities()[0]).consumesAction() && LifeFactorMaskers.isMasked(dragon)
                        && LifeFactorMaskers.isMasked(dragon.getSubEntities()[0]),
                "clicking a dragon body part installs the masker on its living parent");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LODESTONE));
        player.setShiftKeyDown(true);
        try { check(use(dragon.getSubEntities()[0]).consumesAction() && !LifeFactorMaskers.isMasked(dragon),
                "lodestone also removes a masker through a dragon body part"); }
        finally { player.setShiftKeyDown(false); }
        player.getInventory().clearContent();

        player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        var creativeMasker = new ItemStack(Content.LIFE_FACTOR_MASKER, 1);
        player.setItemInHand(InteractionHand.MAIN_HAND, creativeMasker);
        check(use(zombie).consumesAction() && creativeMasker.getCount() == 1 && LifeFactorMaskers.isMasked(zombie),
                "creative use installs a masker without consuming it");
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);

        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LODESTONE));
        player.setShiftKeyDown(true);
        try {
            check(use(cow).consumesAction() && !LifeFactorMaskers.isMasked(cow),
                    "sneak-use with lodestone removes an installed masker");
        } finally { player.setShiftKeyDown(false); }
        var returned = maskerInInventory(player);
        check(returned != null && returned.getOrDefault(DataComponents.CUSTOM_NAME, Component.empty())
                        .equals(Component.literal("probe masker")),
                "removal returns the installed item with its custom components");
        if (returned != null) returned.shrink(1);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LODESTONE));
        player.setShiftKeyDown(true);
        try { check(use(stand).consumesAction() && !LifeFactorMaskers.isMasked(stand),
                "lodestone removes masker from a non-mob living entity"); }
        finally { player.setShiftKeyDown(false); }
        ItemStack standReturn = maskerInInventory(player);
        if (standReturn != null) standReturn.shrink(1);

        var fullTarget = creature(EntityTypes.COW, 14.5, 220, 8.5);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Content.LIFE_FACTOR_MASKER));
        check(use(fullTarget).consumesAction(), "fallback fixture masker installed");
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++)
            player.getInventory().setItem(slot, new ItemStack(Items.DIRT, 64));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LODESTONE));
        player.setShiftKeyDown(true);
        try { check(use(fullTarget).consumesAction() && !LifeFactorMaskers.isMasked(fullTarget),
                "removal clears attachment when inventory has no room"); }
        finally { player.setShiftKeyDown(false); }
        check(maskerDrops(fullTarget) == 1, "full-inventory removal drops exactly one masker");

        var doomed = creature(EntityTypes.ZOMBIE, 8.5, 220, 8.5);
        player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Content.LIFE_FACTOR_MASKER));
        use(doomed);
        doomed.setHealth(0);
        doomed.die(level.damageSources().generic());
        doomed.die(level.damageSources().generic());
        check(!LifeFactorMaskers.isMasked(doomed) && maskerDrops(doomed) == 1,
                "death returns installed masker exactly once and clears the attachment");
        var removed = creature(EntityTypes.COW, 4.5, 220, 8.5);
        use(removed);
        removed.remove(Entity.RemovalReason.KILLED);
        check(!LifeFactorMaskers.isMasked(removed) && maskerDrops(removed) == 1,
                "native killed removal returns a masker for nonstandard mob death paths");
        check(!TelescopeVision.isHiddenFromLifeVision(stand), "unmasked non-mob living entity remains visible");
        finish(server);
    }

    private <T extends Entity> T creature(net.minecraft.world.entity.EntityType<T> type, double x, double y, double z) {
        T entity = type.create(level, EntitySpawnReason.COMMAND);
        if (entity == null) throw new AssertionError("could not create " + type);
        entity.setPos(x, y, z);
        if (entity instanceof net.minecraft.world.entity.Mob mob) mob.setNoAi(true);
        if (!level.addFreshEntity(entity)) throw new AssertionError("could not add " + type);
        spawned.add(entity);
        return entity;
    }

    private net.minecraft.world.InteractionResult use(Entity entity) {
        return UseEntityCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, entity, null);
    }

    private ItemStack maskerInInventory(ServerPlayer actor) {
        for (int slot = 0; slot < actor.getInventory().getContainerSize(); slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (stack.is(Content.LIFE_FACTOR_MASKER)) return stack;
        }
        return null;
    }

    private int maskerDrops(Entity around) {
        var drops = level.getEntitiesOfClass(ItemEntity.class, around.getBoundingBox().inflate(2),
                item -> item.getItem().is(Content.LIFE_FACTOR_MASKER));
        for (ItemEntity item : drops) if (!spawned.contains(item)) spawned.add(item);
        return drops.stream().mapToInt(item -> item.getItem().getCount()).sum();
    }

    private void check(boolean passed, String description) {
        checks.add((passed ? "PASS: " : "FAIL: ") + description);
        if (!passed) throw new AssertionError(description);
    }

    private void finish(MinecraftServer server) {
        if (done) return;
        done = true;
        for (Entity entity : spawned) if (!entity.isRemoved()) entity.discard();
        if (player != null && !player.isRemoved()) player.discard();
        if (!wasForced && level != null) level.setChunkForced(0, 0, false);
        var report = new LinkedHashMap<String, Object>();
        report.put("status", checks.stream().noneMatch(entry -> entry.startsWith("FAIL:")) ? "PASS" : "FAIL");
        report.put("checks", checks);
        try {
            Path output = Path.of(System.getProperty("gv2.edgeReport", ".tools/life-factor-masker-probe.json"))
                    .toAbsolutePath().normalize();
            if (output.getParent() != null) Files.createDirectories(output.getParent());
            Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
            System.out.println("GV2_LIFE_FACTOR_MASKER " + new GsonBuilder().create().toJson(Map.of("status", report.get("status"), "checks", checks)));
        } catch (Exception outputError) { outputError.printStackTrace(); }
        if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false);
    }
}
