package dev.govnoshevanie2;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;

/** Processed ghast recordings scoped to the marked Darkst variant. */
public final class DarkstSounds {
    private DarkstSounds() {}

    public static SoundEvent replace(Entity source, SoundEvent sound) {
        if (!Darkst.isDarkst(source)) return sound;
        if (sound == SoundEvents.GHAST_AMBIENT) return Content.DARKST_AMBIENT;
        if (sound == SoundEvents.GHAST_DEATH) return Content.DARKST_DEATH;
        if (sound == SoundEvents.GHAST_HURT) return Content.DARKST_HURT;
        if (sound == SoundEvents.GHAST_SCREAM) return Content.DARKST_SCREAM;
        if (sound == SoundEvents.GHAST_SHOOT) return Content.DARKST_SHOOT;
        if (sound == SoundEvents.GHAST_WARN) return Content.DARKST_WARN;
        return sound;
    }
}
