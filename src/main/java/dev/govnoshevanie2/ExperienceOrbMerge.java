package dev.govnoshevanie2;

import net.minecraft.world.entity.ExperienceOrb;

/** Exact value aggregation for the native orb scan and merge lifecycle. */
public final class ExperienceOrbMerge {
    private static final long MAX_VALUE = Integer.MAX_VALUE;

    private ExperienceOrbMerge() {}

    public static boolean canMerge(ExperienceOrb target, ExperienceOrb source) {
        if (target == source || !target.isAlive() || !source.isAlive() || target.level() != source.level()) return false;
        int targetValue = target.getValue(), sourceValue = source.getValue();
        int targetCount = access(target).govnoshevanie2$getCount();
        int sourceCount = access(source).govnoshevanie2$getCount();
        if (targetValue <= 0 || sourceValue <= 0 || targetCount <= 0 || sourceCount <= 0) return false;
        long total = (long) targetValue * targetCount + (long) sourceValue * sourceCount;
        // Wide values are persisted separately by our native save hook.
        return total <= MAX_VALUE;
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

    /** Keep the client-visible native value equal to the full amount whenever it fits one payout. */
    public static void compact(ExperienceOrb orb) {
        if (access(orb).govnoshevanie2$getCount() <= 1 || orb.getValue() <= 0) return;
        long total = totalExperience(orb);
        if (total <= 0 || total > MAX_VALUE) return;
        access(orb).govnoshevanie2$setValue((int) total);
        access(orb).govnoshevanie2$setCount(1);
    }

    /** Consume native spawn-merged portions in the same pickup, without changing their saved Value. */
    public static int pickupExperience(ExperienceOrb orb, int value) {
        int count = access(orb).govnoshevanie2$getCount();
        if (value <= 0 || count <= 1) return value;
        int portions = Math.min(count, Integer.MAX_VALUE / value);
        // Native playerTouch subtracts one more portion after applying Mending and XP.
        // Leave any amount beyond a single int payout in the original orb.
        access(orb).govnoshevanie2$setCount(count - portions + 1);
        return value * portions;
    }

    private static ExperienceOrbMergeAccess access(ExperienceOrb orb) {
        return (ExperienceOrbMergeAccess) (Object) orb;
    }
}
