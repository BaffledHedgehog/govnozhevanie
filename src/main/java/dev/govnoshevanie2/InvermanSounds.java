package dev.govnoshevanie2;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;

/** Time-reversed Enderman recordings, scoped to Invermen only. */
public final class InvermanSounds {
    private InvermanSounds() {}

    static void teleportAt(net.minecraft.server.level.ServerLevel level,net.minecraft.world.phys.Vec3 position) {
        level.playSound(null,position.x,position.y,position.z,Content.INVERMAN_TELEPORT,
                net.minecraft.sounds.SoundSource.HOSTILE,.8f,1f);
    }

    public static SoundEvent replace(Entity source, SoundEvent sound) {
        if (!Inverman.isInverman(source)) return sound;
        if (sound == SoundEvents.ENDERMAN_AMBIENT) return Content.INVERMAN_AMBIENT;
        if (sound == SoundEvents.ENDERMAN_DEATH) return Content.INVERMAN_DEATH;
        if (sound == SoundEvents.ENDERMAN_HURT) return Content.INVERMAN_HURT;
        if (sound == SoundEvents.ENDERMAN_SCREAM) return Content.INVERMAN_SCREAM;
        if (sound == SoundEvents.ENDERMAN_STARE) return Content.INVERMAN_STARE;
        if (sound == SoundEvents.ENDERMAN_TELEPORT) return Content.INVERMAN_TELEPORT;
        return sound;
    }
}
