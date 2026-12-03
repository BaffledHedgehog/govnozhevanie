package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;

/** Persistent variant of the original zombie: no replacement entity, UUID or AI reset. */
public final class PhaseleonZombie {
    private static final MobVariant VARIANT = new MobVariant("phaseleon_zombie", "phaseleon_health_initialized", EntityTypes.ZOMBIE);
    private static final Identifier SPEED = Govnoshevanie2.id("phaseleon_speed");

    private PhaseleonZombie() {}

    public static void prepareSummon(CompoundTag data) {
        VARIANT.prepareSummon(data);
    }

    public static boolean isPhase(Entity entity) {
        return VARIANT.matches(entity);
    }

    /** Called before ChunkMap can pair this entity with any client. */
    public static void prepareTracking(Entity entity) {
        if (entity.getType() != EntityTypes.ZOMBIE || !(entity instanceof Zombie zombie)) return;
        // FALSE is persisted too. Reloading a normal zombie never grants a second roll.
        if (VARIANT.select(zombie)) {
            float ratio = zombie.getHealth() / zombie.getMaxHealth();
            var maximum = zombie.getAttribute(Attributes.MAX_HEALTH);
            maximum.removeModifier(Identifier.withDefaultNamespace("leader_zombie_bonus"));
            VARIANT.health(zombie, 40, ratio);
            var speed = zombie.getAttribute(Attributes.MOVEMENT_SPEED);
            if (!speed.hasModifier(SPEED)) {
                speed.addPermanentModifier(new AttributeModifier(SPEED, .3,
                        AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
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
