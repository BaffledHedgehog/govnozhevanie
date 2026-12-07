package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** A persisted negative result is as important as a persisted rare variant. */
final class MobVariant {
    private final EntityType<?> type;
    private final AttachmentType<Boolean> selected, healthInitialized;

    /** Keep native target selection/retaliation, including non-player attackers. */
    static LivingEntity attackTarget(Mob mob) {
        LivingEntity target = mob.getTarget();
        return mob.isAlive() && !mob.isNoAi() && target != null && target.isAlive()
                && target.level() == mob.level() && !target.isSpectator()
                && !(target instanceof Player player && player.isCreative()) ? target : null;
    }

    MobVariant(String name, String healthKey, EntityType<?> type) {
        this.type = type;
        selected = AttachmentRegistry.createPersistent(Govnoshevanie2.id(name), Codec.BOOL);
        healthInitialized = AttachmentRegistry.createPersistent(Govnoshevanie2.id(healthKey), Codec.BOOL);
    }

    void prepareSummon(CompoundTag data) {
        var attachments = data.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
        attachments.putBoolean(selected.identifier().toString(), true);
        data.put(AttachmentTarget.NBT_ATTACHMENT_KEY, attachments);
    }

    boolean matches(Entity entity) {
        return entity.getType() == type && Boolean.TRUE.equals(((AttachmentTarget)entity).getAttached(selected));
    }

    void mark(Mob mob) {
        if (mob.getType() != type) throw new IllegalArgumentException("Wrong entity type for variant");
        ((AttachmentTarget)mob).setAttached(selected, true);
    }

    boolean select(Mob mob) {
        return select(mob, true);
    }

    boolean select(Mob mob, boolean allowRandomSpawn) {
        if (mob.getType() != type) return false;
        var data = (AttachmentTarget)mob;
        if (!data.hasAttached(selected)) {
            int chance = 1;
            if (type == net.minecraft.world.entity.EntityTypes.ENDERMAN
                    || mob.level().dimension() != net.minecraft.world.level.Level.END)
                chance += (int)Math.min(99, Math.hypot(mob.getX(), mob.getZ()) / 1000);
            data.setAttached(selected, allowRandomSpawn && mob.getRandom().nextInt(100) < chance);
        }
        return matches(mob);
    }

    void health(Mob mob, double maximum) {
        health(mob, maximum, mob.getHealth() / mob.getMaxHealth());
    }

    void health(Mob mob, double maximum, float ratio) {
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(maximum);
        var data = (AttachmentTarget)mob;
        if (!Boolean.TRUE.equals(data.getAttached(healthInitialized))) {
            mob.setHealth(Math.min(mob.getMaxHealth(), ratio * mob.getMaxHealth()));
            data.setAttached(healthInitialized, true);
        }
    }
}
