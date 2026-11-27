package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;

/** Persistent variant of the original zombie: no replacement entity, UUID or AI reset. */
public final class PhaseleonZombie {
    private static final AttachmentType<Boolean> VARIANT = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("phaseleon_zombie"), Codec.BOOL);
    private static final AttachmentType<Boolean> HEALTH_INITIALIZED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("phaseleon_health_initialized"), Codec.BOOL);

    private PhaseleonZombie() {}

    public static void prepareSummon(CompoundTag data) {
        var attachments = data.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
        attachments.putBoolean(VARIANT.identifier().toString(), true);
        data.put(AttachmentTarget.NBT_ATTACHMENT_KEY, attachments);
    }

    public static boolean isPhase(Entity entity) {
        return entity.getType() == EntityTypes.ZOMBIE
                && Boolean.TRUE.equals(((AttachmentTarget)entity).getAttached(VARIANT));
    }

    /** Called before ChunkMap can pair this entity with any client. */
    public static void prepareTracking(Entity entity) {
        if (entity.getType() != EntityTypes.ZOMBIE || !(entity instanceof Zombie zombie)) return;
        // FALSE is persisted too. Reloading a normal zombie never grants a second roll.
        var data = (AttachmentTarget)entity;
        if (!data.hasAttached(VARIANT)) data.setAttached(VARIANT, zombie.getRandom().nextInt(100) == 0);
        if (isPhase(zombie)) {
            float healthRatio = zombie.getHealth() / zombie.getMaxHealth();
            var maximum = zombie.getAttribute(Attributes.MAX_HEALTH);
            maximum.removeModifier(Identifier.withDefaultNamespace("leader_zombie_bonus"));
            maximum.setBaseValue(40);
            if (!Boolean.TRUE.equals(data.getAttached(HEALTH_INITIALIZED))) {
                zombie.setHealth(Math.min(zombie.getMaxHealth(), healthRatio * zombie.getMaxHealth()));
                data.setAttached(HEALTH_INITIALIZED, true);
            }
            PolymerEntityUtils.setPolymerEntity(zombie, new PhaseleonPresentation(zombie));
        }
    }

    public static void initialize() {
        // An overlay marks the registry entry server-only. Never overlay a vanilla entity type:
        // registry sync would omit ZOMBIE and shift the client's remaining entity type IDs.
        PolymerEntityUtils.registerPolymerEntityConstructor(EntityTypes.ZOMBIE,
                zombie -> isPhase(zombie) ? new PhaseleonPresentation(zombie) : null);
        ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, damage, blocked) -> {
            if (victim instanceof ServerPlayer player) PhaseEffects.afterPlayerDamage(player, source, damage, blocked);
            if (damage <= 0 || blocked || !(victim.level() instanceof ServerLevel level)) return;
            if (victim instanceof Zombie zombie && isPhase(zombie) && zombie.isAlive()
                    && zombie.getRandom().nextBoolean()) {
                Entity attacker = source.getEntity() instanceof ServerPlayer ? source.getEntity() : null;
                var destination = SafeTeleport.find(level, zombie, 15, 1, attacker, 7);
                if (destination != null) PhaseEffects.teleportZombie(zombie, destination);
            }
        });
        PhaseEffects.initialize();
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (isPhase(entity) && entity.level() instanceof ServerLevel level
                    && level.getGameRules().get(GameRules.MOB_DROPS)) {
                entity.spawnAtLocation(level, new ItemStack(Content.TRANSFORMING_LENS));
            }
        });
    }
}
