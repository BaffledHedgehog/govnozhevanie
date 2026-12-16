package dev.govnoshevanie2;

import java.util.SplittableRandom;
import java.util.function.DoubleSupplier;

/** Unbounded quality distribution for Nexus artifacts. */
public final class NexusArtifactQuality {
    private static final double LN5 = Math.log(5.0);
    private static final double RANDOM_BLOCK_LOG = 53.0 * Math.log(2.0);

    private NexusArtifactQuality() {}

    /** Relative density at a quality and depth; the common factor is 50. */
    public static double weight(double quality, int depth) {
        requireQuality(quality);
        double delta = quality - mean(depth);
        return 50.0 * Math.exp(-LN5 * Math.abs(delta));
    }

    /** Draws from the continuous density proportional to 5^-|q-mu|, q >= 0. */
    public static double sample(SplittableRandom random, int depth) {
        if (random == null) throw new NullPointerException("random");
        return sample(random::nextDouble, depth);
    }

    /** Samples both exponential legs without imposing a single random word's tail limit. */
    public static double sample(DoubleSupplier random, int depth) {
        if(random==null)throw new NullPointerException("random");
        double mu=mean(depth);
        double leftMass=-Math.expm1(-LN5*mu);
        if(nextUnit(random)<leftMass/(1.0+leftMass)) {
            // This leg is an exponential conditioned on distance <= mu. The
            // overall expected number of exponential draws is less than two.
            double distance;
            do {distance=exponential(random)/LN5;}while(distance>mu);
            return Math.max(0,mu-distance);
        }
        return Math.min(Double.MAX_VALUE,mu+exponential(random)/LN5);
    }

    /** A zero 53-bit word identifies a smaller interval, rather than a capped tail. */
    private static double exponential(DoubleSupplier random) {
        double offset=0;
        double unit;
        while((unit=nextUnit(random))==0.0) {
            double next=offset+RANDOM_BLOCK_LOG;
            if(!Double.isFinite(next)||next<=offset)return Double.MAX_VALUE;
            offset=next;
        }
        return Math.min(Double.MAX_VALUE,offset-Math.log(unit));
    }
    private static double nextUnit(DoubleSupplier random) {
        double unit=random.getAsDouble();
        if(!(unit>=0.0&&unit<1.0))throw new IllegalArgumentException("random unit must be in [0, 1)");
        return unit;
    }

    /** Inverse CDF entry point, useful for deterministic callers and validation. */
    public static double sampleFromUnit(double unit, int depth) {
        if (!(unit >= 0.0 && unit < 1.0)) throw new IllegalArgumentException("unit must be in [0, 1)");
        if(unit==0)return 0;
        double mu = mean(depth);
        double a = Math.exp(-LN5 * mu);
        double z = a + unit * (2.0 - a);
        if (z <= 1.0) return z == 0.0 ? 0.0 : mu + Math.log(z) / LN5;
        return mu - Math.log((1.0-unit)*(2.0-a)) / LN5;
    }

    public static double qualityFromUtility(double utility) {
        if (!Double.isFinite(utility) || utility < 0.0) throw new IllegalArgumentException("utility must be finite and nonnegative");
        return Math.log1p(utility) / LN5;
    }

    public static double utilityFromQuality(double quality) {
        requireQuality(quality);
        double exponent = quality * LN5;
        // Saturate only the floating-point representation, never a gameplay quality tier.
        return Math.min(Double.MAX_VALUE,Math.expm1(exponent));
    }

    private static double mean(int depth) {
        return Math.max(0L, (long) depth - 1L) / 19.0;
    }

    private static void requireQuality(double quality) {
        if (!Double.isFinite(quality) || quality < 0.0) throw new IllegalArgumentException("quality must be finite and nonnegative");
    }
}
