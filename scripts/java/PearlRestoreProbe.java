package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.ProjectileOwnerAccessor;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import dev.govnoshevanie2.mixin.PersistentEntitySectionManagerAccessor;
import dev.govnoshevanie2.mixin.ServerLevelEntityManagerAccessor;

/** Console-only test of repeated player-NBT restoration against an already-loaded pearl UUID. */
public final class PearlRestoreProbe implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.pearlRestoreProbeWork", "../.tools/pearl-restore-probe"));
    private ServerLevel level;
    private boolean done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> level = server.overworld());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null) return;
            done = true;
            try {
                Files.createDirectories(WORK);
                run(server);
                Files.writeString(WORK.resolve("result.txt"), "PASS: same-owner saved pearl UUID reused across 5 restore/save cycles; one loaded pearl and one tracked owner reference remained.\n");
                System.out.println("[pearl-restore-probe] PASS: no duplicate entity or tracked ghost across repeated native pearl restore/save cycles");
            } catch (Throwable error) {
                try { Files.writeString(WORK.resolve("result.txt"), "FAIL: " + error + System.lineSeparator()); }
                catch (Exception outputError) { error.addSuppressed(outputError); }
                error.printStackTrace();
            } finally {
                server.halt(false);
            }
        });
    }

    private void run(MinecraftServer server) throws Exception {
        level = server.overworld();
        var profile = new GameProfile(UUID.randomUUID(), "PearlRestoreProbe");
        var player = ProbeActors.create(level, profile);
        player.setPos(0.5, 80, 0.5);
        level.addNewPlayer(player);
        var pearl = new ThrownEnderpearl(level, player, new ItemStack(Items.ENDER_PEARL));
        pearl.setPos(0.5, 82, 0.5);
        require(level.addFreshEntity(pearl), "native pearl added to test level");
        require(player.getEnderPearls().size() == 1 && player.getEnderPearls().contains(pearl),
                "new pearl is tracked by its loaded owner");

        for (int cycle = 0; cycle < 5; cycle++) {
            TagValueOutput saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
            player.saveWithoutId(saved);
            CompoundTag savedPlayer = saved.buildResult();
            CompoundTag pearlData = savedPlayer.getListOrEmpty("ender_pearls").getCompoundOrEmpty(0);
            var pearlInput = TagValueInput.create(ProblemReporter.DISCARDING,
                    server.registryAccess(), pearlData);
            UUID savedUuid = pearlInput.read("UUID", UUIDUtil.CODEC).orElse(null);
            UUID savedOwner = pearlInput.read("Owner", UUIDUtil.CODEC).orElse(null);
            var savedDimension = pearlInput.read("ender_pearl_dimension", Level.RESOURCE_KEY_CODEC).orElse(null);
            var savedPosition = pearlInput.read("Pos", net.minecraft.world.phys.Vec3.CODEC).orElse(null);
            require(pearl.getUUID().equals(savedUuid) && player.getUUID().equals(savedOwner)
                            && level.dimension().equals(savedDimension) && savedPosition != null,
                    "native pearl save fields decode as expected: liveUUID=" + pearl.getUUID()
                            + ", savedUUID=" + savedUuid + ", owner=" + savedOwner
                            + ", dimension=" + savedDimension + ", position=" + savedPosition + ", data=" + pearlData);
            Entity visibleBeforeRestore = level.getEntityInAnyDimension(savedUuid);
            Entity sectionBeforeRestore = findInSavedSection(level, savedUuid, savedPosition);
            require(sectionBeforeRestore == pearl,
                    "probe setup must retain the saved pearl in its entity section; UUID=" + savedUuid
                            + ", visible=" + visibleBeforeRestore + ", section=" + sectionBeforeRestore
                            + ", data=" + pearlData);
            player.loadAndSpawnEnderPearls(TagValueInput.create(ProblemReporter.DISCARDING,
                    server.registryAccess(), savedPlayer));
            require(findInSavedSection(level, pearl.getUUID(), savedPosition) == pearl,
                    "existing projectile remains in its saved entity section after restore cycle " + cycle
                            + "; visible=" + level.getEntityInAnyDimension(pearl.getUUID()));
            require(isKnownUuid(level, pearl.getUUID()),
                    "UUID remains registered after restore cycle " + cycle);
            require(player.getEnderPearls().size() == 1 && player.getEnderPearls().contains(pearl),
                    "player tracks only the loaded pearl after restore cycle " + cycle);
            EntityReference<Entity> ownerReference = ((ProjectileOwnerAccessor) (Object) pearl)
                    .govnoshevanie2$getOwnerReference();
            require(ownerReference != null && player.getUUID().equals(ownerReference.getUUID())
                            && pearl.getOwner() == player,
                    "existing pearl retains the exact live owner reference after restore cycle " + cycle);
            require(countPearlsInSavedSection(level, pearl.getUUID(), savedPosition) == 1,
                    "exactly one UUID-matching live entity exists in the saved section after restore cycle " + cycle);
        }

        var foreignOwner = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "PearlOtherOwner"));
        foreignOwner.setPos(0.5, 80, 0.5);
        level.addNewPlayer(foreignOwner);
        var foreignCopy = new ThrownEnderpearl(level, foreignOwner, new ItemStack(Items.ENDER_PEARL));
        foreignCopy.setUUID(pearl.getUUID());
        TagValueOutput foreignOutput = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
        foreignCopy.save(foreignOutput);
        foreignOutput.store("ender_pearl_dimension", Level.RESOURCE_KEY_CODEC, level.dimension());
        ListTag foreignPearls = new ListTag();
        foreignPearls.add(foreignOutput.buildResult());
        foreignCopy.setOwner(null);
        require(foreignOwner.getEnderPearls().isEmpty(),
                "foreign fixture pearl is unregistered before testing restored saved ownership");
        CompoundTag foreignPlayerData = new CompoundTag();
        foreignPlayerData.put("ender_pearls", foreignPearls);
        foreignOwner.loadAndSpawnEnderPearls(TagValueInput.create(ProblemReporter.DISCARDING,
                server.registryAccess(), foreignPlayerData));
        EntityReference<Entity> ownerReference = ((ProjectileOwnerAccessor) (Object) pearl)
                .govnoshevanie2$getOwnerReference();
        require(findInSavedSection(level, pearl.getUUID(), pearl.position()) == pearl && pearl.getOwner() == player
                        && ownerReference != null && player.getUUID().equals(ownerReference.getUUID()),
                "foreign saved owner cannot claim or replace the already-loaded pearl");
        require(foreignOwner.getEnderPearls().isEmpty()
                        && countPearlsInSavedSection(level, pearl.getUUID(), pearl.position()) == 1,
                "foreign duplicate is discarded without creating a tracked ghost");

        pearl.discard();
        foreignCopy.discard();
        level.removePlayerImmediately(foreignOwner, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
        level.removePlayerImmediately(player, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
    }

    private boolean isKnownUuid(ServerLevel level, UUID uuid) {
        PersistentEntitySectionManager<Entity> manager =
                ((ServerLevelEntityManagerAccessor) level).govnoshevanie2$getEntityManager();
        return manager.isLoaded(uuid);
    }

    private int countPearlsInSavedSection(ServerLevel level, UUID uuid, net.minecraft.world.phys.Vec3 savedPosition) {
        PersistentEntitySectionManager<Entity> manager =
                ((ServerLevelEntityManagerAccessor) level).govnoshevanie2$getEntityManager();
        EntitySectionStorage<Entity> sections =
                ((PersistentEntitySectionManagerAccessor) (Object) manager).govnoshevanie2$getSectionStorage();
        EntitySection<Entity> section = sections.getSection(SectionPos.asLong(BlockPos.containing(savedPosition)));
        if (section == null) return 0;
        return (int) section.getEntities().filter(candidate -> uuid.equals(candidate.getUUID())).count();
    }

    private Entity findInSavedSection(ServerLevel level, UUID uuid, net.minecraft.world.phys.Vec3 savedPosition) {
        PersistentEntitySectionManager<Entity> manager =
                ((ServerLevelEntityManagerAccessor) level).govnoshevanie2$getEntityManager();
        EntitySectionStorage<Entity> sections =
                ((PersistentEntitySectionManagerAccessor) (Object) manager).govnoshevanie2$getSectionStorage();
        EntitySection<Entity> section = sections.getSection(SectionPos.asLong(BlockPos.containing(savedPosition)));
        return section == null ? null : section.getEntities()
                .filter(candidate -> uuid.equals(candidate.getUUID())).findFirst().orElse(null);
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new IllegalStateException(message);
    }
}
