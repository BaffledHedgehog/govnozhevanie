package dev.govnoshevanie2;

import java.util.SplittableRandom;
import java.util.function.DoubleSupplier;

public final class NexusArtifactQualityRulesTest {
    public static void main(String[] args) {
        close(NexusArtifactQuality.weight(0, 1), 50);
        close(NexusArtifactQuality.weight(1, 1), 10);
        close(NexusArtifactQuality.weight(2, 1), 2);
        close(NexusArtifactQuality.weight(3, 1), .4);
        close(NexusArtifactQuality.weight(1, 20), 50);
        close(NexusArtifactQuality.qualityFromUtility(24), 2);
        close(NexusArtifactQuality.utilityFromQuality(2), 24);
        // The first value chooses the mixture leg. Five zero random words
        // extend the tail past any possible single 53-bit inverse-CDF sample.
        double extended=NexusArtifactQuality.sample(sequence(.5,0,0,0,0,0,.5),1);
        require(extended>100&&Double.isFinite(extended));
        close(extended,(5*53+1)*Math.log(2)/Math.log(5));
        double longer=NexusArtifactQuality.sample(sequence(.5,0,0,0,0,0,0,.5),1);
        require(longer>extended);
        // The left leg rejects a distance outside [0,mu], then accepts.
        close(NexusArtifactQuality.sample(sequence(0,0,.5,.5),20),1-Math.log(2)/Math.log(5));
        close(NexusArtifactQuality.sample(sequence(.9,.5),20),1+Math.log(2)/Math.log(5));
        require(NexusArtifactQuality.utilityFromQuality(101) > 0);
        require(NexusArtifactQuality.sampleFromUnit(Math.nextDown(1.0), 1) > 10);
        require(Double.isFinite(NexusArtifactQuality.sampleFromUnit(Math.nextDown(1.0),1)));
        for (int depth : new int[]{Integer.MIN_VALUE, 1, 20, Integer.MAX_VALUE})
            close(NexusArtifactQuality.sampleFromUnit(0.0, depth), 0.0);
        close(NexusArtifactQuality.sampleFromUnit(4.0 / 9.0, 20), 1.0);
        require(NexusArtifactQuality.sampleFromUnit(.5, 20) > 1.0);
        double previous = 0;
        for (double unit : new double[]{0, .1, .5, .9, Math.nextDown(1.0)}) {
            double q = NexusArtifactQuality.sampleFromUnit(unit, 1_000_000);
            require(q >= previous);
            previous = q;
        }
        for (int depth : new int[]{1, 2, 20, 100}) {
            double mean = 0;
            var random = new SplittableRandom(7123);
            for (int i = 0; i < 100_000; i++) mean += NexusArtifactQuality.sample(random, depth);
            mean /= 100_000;
            double mu = Math.max(0, depth - 1) / 19.0;
            double a0 = Math.exp(-Math.log(5.0) * mu);
            double expected = (2 * mu + a0 / Math.log(5.0)) / (2 - a0);
            require(Math.abs(mean - expected) < .035);
        }
        for(int depth:new int[]{1,20,100}){
            var random=new SplittableRandom(0x714aL+depth);double mu=Math.max(0,depth-1)/19.0;
            int left=0,abovePeakPlusOne=0,samples=100_000;
            for(int i=0;i<samples;i++){double q=NexusArtifactQuality.sample(random::nextDouble,depth);require(q>=0&&Double.isFinite(q));if(q<=mu)left++;if(q>mu+1)abovePeakPlusOne++;}
            double a0=Math.exp(-Math.log(5)*mu);
            require(Math.abs(left/(double)samples-(1-a0)/(2-a0))<.012);
            require(Math.abs(abovePeakPlusOne/(double)samples-.2/(2-a0))<.012);
        }
        var a = new SplittableRandom(9); var b = new SplittableRandom(9);
        for (int i=0;i<100;i++) close(NexusArtifactQuality.sample(a, 20), NexusArtifactQuality.sample(b, 20));
    }
    private static DoubleSupplier sequence(double...values){
        return new DoubleSupplier(){private int index;public double getAsDouble(){if(index==values.length)throw new AssertionError("Random sequence exhausted");return values[index++];}};
    }
    private static void close(double a, double b) { require(Math.abs(a-b) <= 1e-9 * Math.max(1, Math.abs(b))); }
    private static void require(boolean ok) { if (!ok) throw new AssertionError(); }
}
