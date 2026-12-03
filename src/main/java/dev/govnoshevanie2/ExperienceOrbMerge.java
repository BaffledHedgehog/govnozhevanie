package dev.govnoshevanie2;

import net.minecraft.world.entity.ExperienceOrb;

/** Exact value aggregation for the native orb scan and merge lifecycle. */
public final class ExperienceOrbMerge {
    private static final long MAX_SAVED_VALUE = Short.MAX_VALUE;

    private ExperienceOrbMerge() {}

    public static boolean canMerge(ExperienceOrb target, ExperienceOrb source) {
        if (target == source || !target.isAlive() || !source.isAlive() || target.level() != source.level()) return false;
        int targetValue = target.getValue(), sourceValue = source.getValue();
        int targetCount = access(target).govnoshevanie2$getCount();
        int sourceCount = access(source).govnoshevanie2$getCount();
        if (targetValue <= 0 || sourceValue <= 0 || targetCount <= 0 || sourceCount <= 0) return false;
        long total = (long) targetValue * targetCount + (long) sourceValue * sourceCount;
        // Vanilla persists Value as a signed short, so larger aggregates would not survive a save.
        return total <= MAX_SAVED_VALUE;
    }

    public static boolean merge(ExperienceOrb target, ExperienceOrb source) {
        if (!canMerge(target, source)) return false;
        long total = totalExperience(target) + totalExperience(source);
        var targetAccess = access(target);
        targetAccess.govnoshevanie2$setValue((int) total);
        targetAccess.govnoshevanie2$setCount(1);
        targetAccess.govnoshevanie2$setAge(Math.min(targetAccess.govnoshevanie2$getAge(),
                access(source).govnoshevanie2$getAge()));
        source.discard();
        return true;
    }

    public static long totalExperience(ExperienceOrb orb) {
        return (long) orb.getValue() * access(orb).govnoshevanie2$getCount();
    }

    private static ExperienceOrbMergeAccess access(ExperienceOrb orb) {
        return (ExperienceOrbMergeAccess) (Object) orb;
    }
}
