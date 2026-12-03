package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.MannequinAccessor;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.*;

/** Inventories live exclusively in the durable store; mannequins are replaceable visual handles. */
public final class PlayerCorpses {
    public static final String TAG = "gv2_corpse";
    private static final String NEW_SUMMON = "gv2_corpse_new";
    private static final List<EquipmentSlot> VISUAL_SLOTS = List.of(EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD);
    private static final Logger LOG = LoggerFactory.getLogger("Govnoshevanie2/Corpses");
    private static final AttachmentType<GlobalPos> GROUND = AttachmentRegistry.create(
            Govnoshevanie2.id("last_safe_ground"), b -> b.persistent(GlobalPos.CODEC).copyOnDeath());
    private static final AttachmentType<Boolean> DEATH_CAPTURED = AttachmentRegistry.createDefaulted(
            Govnoshevanie2.id("corpse_death_captured"), () -> false);
    private static final ThreadLocal<Capture> CAPTURE = new ThreadLocal<>();
    private static final Map<UUID, Mannequin> LOADED = new HashMap<>();
    private static final Map<UUID, CorpseStore.Metadata> METADATA = new HashMap<>();
    private static CorpseStore store;

    private PlayerCorpses() {}

    public static void initialize() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> store = new CorpseStore(
                server.getWorldPath(LevelResource.ROOT).resolve("govnoshevanie2/corpses"), server.registryAccess()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { LOADED.clear(); METADATA.clear(); store = null; });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Mannequin mannequin && isCorpse(entity)) loaded(mannequin);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof Mannequin mannequin) {
                if (LOADED.get(entity.getUUID()) == mannequin) persistPosition(mannequin);
                LOADED.remove(entity.getUUID(), mannequin);
                if (!LOADED.containsKey(entity.getUUID())) METADATA.remove(entity.getUUID());
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                NetherRoofSafety.check(player);
                rememberGround(player);
            }
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!isCorpse(entity)) return InteractionResult.PASS;
            if (player instanceof ServerPlayer serverPlayer && !player.isSpectator()
                    && entity instanceof Mannequin mannequin) collect(serverPlayer, mannequin);
            return InteractionResult.SUCCESS;
        });
        CorpseCommands.initialize();
        CorpseRecovery.initialize();
    }

    public static boolean isCorpse(Entity entity) {
        return entity instanceof Mannequin && entity.entityTags().contains(TAG);
    }

    public static void prepareSummon(CompoundTag data) {
        ListTag tags = data.getListOrEmpty("Tags");
        tags.add(StringTag.valueOf(TAG));
        tags.add(StringTag.valueOf(NEW_SUMMON));
        data.put("Tags", tags);
        data.putBoolean("Invulnerable", true);
    }

    public static void rememberGround(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || !player.onGround()
                || (player.level().dimension() == Level.NETHER && player.getY() >= 127)) return;
        BlockPos feet = player.blockPosition();
        if (!SafeLanding.isSafe(player.level(), feet)) return;
        GlobalPos current = GlobalPos.of(player.level().dimension(), feet);
        AttachmentTarget target = (AttachmentTarget) player;
        if (!current.equals(target.getAttached(GROUND))) target.setAttached(GROUND, current);
    }

    public static Optional<GlobalPos> lastGround(ServerPlayer player) {
        return Optional.ofNullable(((AttachmentTarget) player).getAttached(GROUND));
    }

    /** Wrap only vanilla player death drops, including the closing menu's cursor/crafting contents. */
    public static void deathDrops(ServerPlayer player, Runnable vanilla) {
        if (store == null || player.level().getGameRules().get(GameRules.KEEP_INVENTORY) || player.isSpectator()) {
            vanilla.run(); return;
        }
        AttachmentTarget target = (AttachmentTarget) player;
        if (target.getAttachedOrElse(DEATH_CAPTURED, false)) return;
        target.setAttached(DEATH_CAPTURED, true);
        Capture prior = CAPTURE.get(), capture = new Capture(player.level(), visualEquipment(player));
        CAPTURE.set(capture);
        try {
            player.closeContainer();
            vanilla.run();
        } finally {
            if (prior == null) CAPTURE.remove(); else CAPTURE.set(prior);
        }
        player.experienceLevel = 0;
        player.experienceProgress = 0;
        player.totalExperience = 0;
        UUID id = UUID.randomUUID();
        Optional<GlobalPos> safety = lastGround(player);
        ServerLevel level = player.level();
        Vec3 position = player.position();
        if (position.y < level.getMinY() || (level.dimension() == Level.NETHER && position.y >= 127)) {
            Landing landing = safeFallback(level.getServer(), level, safety);
            level = landing.level; position = landing.position;
        }
        var entry = new CorpseStore.Entry(id, player.getUUID(), player.getGameProfile().name(),
                level.dimension().identifier(), position, System.currentTimeMillis(), capture.experience,
                capture.items, player.getProfile(), safety, capture.visuals);
        try {
            // Persist the empty player before exposing a corpse, so restarting cannot retain both inventories.
            ((dev.govnoshevanie2.mixin.PlayerSaveAccess) player.level().getServer().getPlayerList()).gv2SavePlayer(player);
            store.create(entry);
            CorpseRecovery.add(entry);
            spawn(level, entry);
        } catch (IOException failure) {
            LOG.error("Cannot persist corpse {}; releasing captured death drops", id, failure);
            release(level, position, capture.items, capture.experience);
        }
    }

    public static boolean captureDrop(Entity entity) {
        Capture capture = CAPTURE.get();
        if (capture == null || entity.level() != capture.level || !(entity instanceof ItemEntity item)) return false;
        if (!item.getItem().isEmpty()) capture.items.add(item.getItem().copy());
        return true;
    }

    public static boolean captureExperience(ServerLevel level, int amount) {
        Capture capture = CAPTURE.get();
        if (capture == null || capture.level != level) return false;
        capture.experience = (int) Math.min(Integer.MAX_VALUE, (long) capture.experience + Math.max(0, amount));
        return true;
    }

    public static CorpseStore database() { return Objects.requireNonNull(store, "Server is not running"); }

    private static void loaded(Mannequin entity) {
        if (store == null) return;
        try {
            Optional<CorpseStore.Entry> found = store.get(entity.getUUID());
            if (entity.removeTag(NEW_SUMMON) && found.isEmpty()) {
                var entry = new CorpseStore.Entry(entity.getUUID(), new UUID(0, 0), "",
                        entity.level().dimension().identifier(), entity.position(), System.currentTimeMillis(),
                        0, List.of(), entity.getProfile(), Optional.empty());
                store.create(entry); found = Optional.of(entry);
                CorpseRecovery.add(entry);
            }
            if (found.isEmpty()) { entity.discard(); return; }
            var entry = found.get();
            if (!entry.dimension().equals(entity.level().dimension().identifier())
                    || entry.position().distanceToSqr(entity.position()) > 1) { entity.discard(); return; }
            Mannequin previous = LOADED.putIfAbsent(entry.id(), entity);
            if (previous != null && previous != entity) { entity.discard(); return; }
            METADATA.put(entry.id(), metadata(entry));
            configure(entity, entry);
        } catch (IOException failure) {
            LOG.error("Cannot read corpse {}; keeping it protected", entity.getUUID(), failure);
        }
    }

    private static void configure(Mannequin entity, CorpseStore.Entry entry) {
        entity.addTag(TAG);
        entity.setPermanentlyInvulnerable(true);
        entity.setNoGravity(false);
        entity.setSilent(true);
        var accessor = (MannequinAccessor) entity;
        accessor.gv2SetProfile(entry.profile());
        accessor.gv2SetImmovable(false);
        accessor.phaseleonHideDescription(true);
        entity.setPose(Pose.SWIMMING);
        entity.setCustomName(Component.translatable("entity.govnoshevanie2.player_corpse", entry.ownerName()));
        entity.setCustomNameVisible(false);
        var visuals = entry.visuals();
        for (int i = 0; i < VISUAL_SLOTS.size(); i++) {
            ItemStack item = i < visuals.size() ? visuals.get(i) : ItemStack.EMPTY;
            entity.setItemSlot(VISUAL_SLOTS.get(i), item.copy());
        }
    }

    private static Mannequin spawn(ServerLevel level, CorpseStore.Entry entry) {
        Mannequin corpse = EntityTypes.MANNEQUIN.create(level, EntitySpawnReason.TRIGGERED);
        if (corpse == null) throw new IllegalStateException("Cannot create native mannequin");
        corpse.setUUID(entry.id());
        corpse.setPos(entry.position());
        configure(corpse, entry);
        if (level.addFreshEntity(corpse)) {
            LOADED.put(entry.id(), corpse);
            METADATA.put(entry.id(), metadata(entry));
        }
        return corpse;
    }

    public static boolean collect(ServerPlayer player, Mannequin corpse) {
        if (store == null || corpse.isRemoved() || corpse.level() != player.level()
                || player.distanceToSqr(corpse) > 64 || player.isSpectator()) return false;
        try {
            if (LOADED.get(corpse.getUUID()) == corpse) persistPosition(corpse);
            Optional<CorpseStore.Entry> found = store.get(corpse.getUUID());
            if (found.isEmpty()) { corpse.discard(); return false; }
            var entry = found.get();
            if (!entry.dimension().equals(corpse.level().dimension().identifier())
                    || entry.position().distanceToSqr(corpse.position()) > 1) { corpse.discard(); return false; }
            Optional<CorpseStore.Entry> claimed = store.claim(corpse.getUUID());
            if (claimed.isEmpty()) return false;
            CorpseRecovery.remove(corpse.getUUID());
            corpse.discard();
            release(player.level(), corpse.position(), claimed.get().items(), claimed.get().experience());
            return true;
        } catch (IOException failure) { LOG.error("Cannot claim corpse {}", corpse.getUUID(), failure); return false; }
    }

    private static void release(ServerLevel level, Vec3 position, List<ItemStack> items, int experience) {
        for (ItemStack stack : items) {
            var drop = new ItemEntity(level, position.x, position.y + .25, position.z, stack.copy());
            drop.setDefaultPickUpDelay();
            level.addFreshEntity(drop);
        }
        ExperienceOrb.award(level, position.add(0, .25, 0), experience);
    }

    /** Called before the vanilla below-world check: even a failed rescue must never kill the mannequin. */
    public static void rescue(Entity entity) {
        if (store == null || !(entity instanceof Mannequin corpse)) return;
        if (entity.getY() >= entity.level().getMinY()) {
            if (entity.tickCount % 20 == 0 && LOADED.get(entity.getUUID()) == corpse) persistPosition(corpse);
            return;
        }
        var metadata = METADATA.get(entity.getUUID());
        try {
            if (metadata == null) {
                var entry = store.get(entity.getUUID());
                if (entry.isEmpty()) { entity.discard(); return; }
                metadata = metadata(entry.get());
            }
            Landing landing = safeFallback(((ServerLevel) entity.level()).getServer(), (ServerLevel) entity.level(), metadata.safety());
            relocate(corpse.getUUID(), landing.level, landing.position, corpse);
        } catch (IOException failure) { LOG.error("Cannot relocate void corpse {}", entity.getUUID(), failure); }
    }

    public static boolean relocate(UUID id, ServerLevel level, Vec3 position) throws IOException {
        return relocate(id, level, position, null);
    }

    private static boolean relocate(UUID id, ServerLevel level, Vec3 position, Mannequin knownEntity) throws IOException {
        if (store.get(id).isEmpty()) return false;
        store.move(id, level.dimension().identifier(), position);
        var entry = store.get(id).orElseThrow();
        CorpseRecovery.add(entry);
        Mannequin previous = knownEntity != null ? knownEntity : LOADED.get(id);
        if (previous == null) {
            for (ServerLevel dimension : level.getServer().getAllLevels()) {
                if (dimension.getEntity(id) instanceof Mannequin nativeEntity && !nativeEntity.isRemoved()) {
                    previous = nativeEntity; break;
                }
            }
        }
        if (previous != null && !previous.isRemoved()) {
            boolean moved = previous.teleportTo(level, position.x, position.y, position.z,
                    Set.of(), previous.getYRot(), previous.getXRot(), true);
            if (moved) { previous.setDeltaMovement(Vec3.ZERO); previous.resetFallDistance(); METADATA.put(id, metadata(entry)); }
            return moved;
        }
        // Load only the destination chunk. Corpses never keep chunks force-loaded.
        level.getChunk(BlockPos.containing(position));
        recoverHandle(id, level);
        return true;
    }

    /** Reconciliation is indexed by corpse chunk, never a scan of entities or inventories. */
    static void recoverHandle(UUID id, ServerLevel level) throws IOException {
        Mannequin loaded = LOADED.get(id);
        if (loaded != null && !loaded.isRemoved()) return;
        if (level.getEntity(id) != null) return; // A removed entity leaves the native UUID table at tick end.
        var found = store.get(id);
        if (found.isEmpty() || !found.get().dimension().equals(level.dimension().identifier())) return;
        Vec3 p = found.get().position();
        if (level.getChunkSource().getChunkNow(BlockPos.containing(p).getX() >> 4, BlockPos.containing(p).getZ() >> 4) != null)
            spawn(level, found.get());
    }

    private static void persistPosition(Mannequin corpse) {
        if (store == null || corpse.getY() < corpse.level().getMinY()) return;
        var previous = METADATA.get(corpse.getUUID());
        if (previous == null || (previous.dimension().equals(corpse.level().dimension().identifier())
                && previous.position().distanceToSqr(corpse.position()) < .0001)) return;
        try {
            if (store.get(corpse.getUUID()).isEmpty()) return;
            store.move(corpse.getUUID(), corpse.level().dimension().identifier(), corpse.position());
            var entry = store.get(corpse.getUUID()).orElseThrow();
            METADATA.put(entry.id(), metadata(entry));
            CorpseRecovery.add(entry);
        } catch (IOException failure) { LOG.error("Cannot save corpse position {}", corpse.getUUID(), failure); }
    }

    private static Landing safeFallback(MinecraftServer server, ServerLevel original, Optional<GlobalPos> remembered) {
        if (remembered.isPresent()) {
            GlobalPos safe = remembered.get();
            ServerLevel level = server.getLevel(safe.dimension());
            if (level != null) {
                level.getChunk(safe.pos());
                if (SafeLanding.isSafe(level, safe.pos())) return new Landing(level, Vec3.atBottomCenterOf(safe.pos()));
                Optional<Vec3> nearby = nearbySurface(level, safe.pos());
                if (nearby.isPresent()) return new Landing(level, nearby.get());
            }
        }
        var spawn = server.getRespawnData();
        ServerLevel level = server.getLevel(spawn.dimension());
        if (level == null) level = server.overworld();
        BlockPos point = spawn.pos();
        level.getChunk(point);
        if (SafeLanding.isSafe(level, point)) return new Landing(level, Vec3.atBottomCenterOf(point));
        Optional<Vec3> nearby = nearbySurface(level, point);
        if (nearby.isPresent()) return new Landing(level, nearby.get());
        // Retain a protected, floating handle if a custom void-only world has no floor at all.
        return new Landing(level, Vec3.atBottomCenterOf(point).add(0, 2, 0));
    }

    private static Optional<Vec3> nearbySurface(ServerLevel level, BlockPos origin) {
        for (int radius = 0; radius <= 16; radius++) for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                int x = origin.getX() + dx, z = origin.getZ() + dz;
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;
                if (level.dimension() == Level.NETHER) {
                    var below = SafeLanding.findInColumnBelowRoof(level, x, z);
                    if (below.isPresent()) return below;
                } else {
                    BlockPos feet = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                    if (SafeLanding.isSafe(level, feet)) return Optional.of(Vec3.atBottomCenterOf(feet));
                }
            }
        return Optional.empty();
    }

    private static CorpseStore.Metadata metadata(CorpseStore.Entry e) {
        return new CorpseStore.Metadata(e.id(), e.owner(), e.ownerName(), e.dimension(), e.position(), e.created(), e.experience(), e.safety());
    }
    private static List<ItemStack> visualEquipment(ServerPlayer player) {
        List<ItemStack> copies = new ArrayList<>(VISUAL_SLOTS.size());
        for (EquipmentSlot slot : VISUAL_SLOTS) copies.add(player.getItemBySlot(slot).copy());
        return List.copyOf(copies);
    }
    private record Landing(ServerLevel level, Vec3 position) {}
    private static final class Capture {
        final ServerLevel level;
        final List<ItemStack> items = new ArrayList<>();
        final List<ItemStack> visuals;
        int experience;
        Capture(ServerLevel level, List<ItemStack> visuals) { this.level = level; this.visuals = visuals; }
    }
}
