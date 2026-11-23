package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import eu.pb4.polymer.core.api.entity.PolymerEntity;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.nbt.CompoundTag;

/** Persistent variant of the original zombie: no replacement entity, UUID or AI reset. */
public final class PhaseleonZombie {
    private static final AttachmentType<Boolean> VARIANT = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("phaseleon_zombie"), Codec.BOOL);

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
            PolymerEntityUtils.setPolymerEntity(zombie, new PhaseleonPresentation(zombie));
        }
    }

    public static void initialize() {
        // Preserve the native type for ordinary zombies; the per-entity provider selects MANNEQUIN.
        PolymerEntityUtils.registerOverlay(EntityTypes.ZOMBIE, (original, context) -> EntityTypes.ZOMBIE,
                (java.util.function.Function<Zombie, PolymerEntity>) zombie ->
                        isPhase(zombie) ? new PhaseleonPresentation(zombie) : null);
        ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, damage, blocked) -> {
            if (damage <= 0 || blocked || !(victim.level() instanceof ServerLevel level)) return;
            if (victim instanceof Zombie zombie && isPhase(zombie) && zombie.isAlive()
                    && zombie.getRandom().nextBoolean()) {
                Entity attacker = source.getEntity() instanceof ServerPlayer ? source.getEntity() : null;
                var destination = SafeTeleport.find(level, zombie, 15, 1, attacker, 7);
                if (destination != null) PhaseEffects.teleportZombie(zombie, destination, attacker);
            }
            if (victim instanceof ServerPlayer player && source.getEntity() instanceof Zombie zombie
                    && isPhase(zombie) && source.is(DamageTypes.MOB_ATTACK)) {
                // Sent after the damage sound/event packet, then once more after the attack completes.
                player.connection.send(new ClientboundStopSoundPacket(null, null));
                PhaseEffects.stopAttackSounds(player);
                if (player.isAlive() && zombie.getRandom().nextBoolean()) {
                    var destination = SafeTeleport.find(level, player, 25, 5, null, 0);
                    if (destination != null) PhaseEffects.teleportPlayer(player, destination);
                }
            }
        });
        PhaseEffects.initialize();
    }
}
