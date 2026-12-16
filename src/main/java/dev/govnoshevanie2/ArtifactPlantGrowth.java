package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** Small native-random-tick growth adjustments for common plants. */
public final class ArtifactPlantGrowth {
    private ArtifactPlantGrowth() {}

    private static double rating(ServerLevel level, BlockPos pos) {
        return ArtifactUtility.nearbyValue(level, Vec3.atCenterOf(pos), "crop_growth");
    }

    /** Keeps the native trial and offers an additional chance only on its failed outcome. */
    public static int extraIntSuccess(int nativeRoll, int bound, ServerLevel level, BlockPos pos, RandomSource random) {
        if (nativeRoll == 0 || bound <= 1) return nativeRoll;
        double growth = rating(level, pos);
        if (!(growth > 0)) return nativeRoll;
        double chance = Math.min(1, growth / (bound - 1.0));
        return random.nextDouble() < chance ? 0 : nativeRoll;
    }

    /** Scale native growth probability while leaving block-space and direction rolls untouched. */
    public static double scaleGrowthRoll(double nativeRoll, ServerLevel level, BlockPos pos) {
        double growth = rating(level, pos);
        return growth > 0 ? nativeRoll / (1 + growth) : nativeRoll;
    }

    /** Advance existing age locally, preserving fractional ratings and each plant's stage ceiling. */
    public static int advanceAge(int age, int maxAge, ServerLevel level, BlockPos pos, RandomSource random) {
        if (age >= maxAge) return maxAge;
        double growth = rating(level, pos);
        if (!(growth > 0)) return age;
        double whole = Math.floor(growth);
        int advance = (int)Math.min(maxAge - (long)age, whole);
        if (advance < maxAge - age && growth - whole > random.nextDouble()) advance++;
        return Math.min(maxAge, age + advance);
    }
}
