package dev.govnoshevanie2;

import java.util.SplittableRandom;
import java.util.function.DoubleSupplier;

public final class NexusArtifactQualityRulesTest {
    public static void main(String[] args) {
        NexusRelicOutlierRulesTest.run();
        close(NexusArtifactQuality.weight(0, 1), 50);
        close(NexusArtifactQuality.weight(1, 1), 10);
        close(NexusArtifactQuality.weight(2, 1), 2);
        close(NexusArtifactQuality.weight(3, 1), .4);
        close(NexusArtifactQuality.depthMultiplier(1), 1);
        close(NexusArtifactQuality.depthMultiplier(10), 2);
        close(NexusArtifactQuality.depthMultiplier(19), 3);
        close(NexusArtifactQuality.weight(2, 10), 10);
        close(NexusArtifactQuality.qualityFromUtility(24), 2);
        close(NexusArtifactQuality.utilityFromQuality(2), 24);
        // Zero words extend the tail beyond a single random word, without a cap.
        double extended=NexusArtifactQuality.sample(sequence(0,0,0,0,0,.5),1);
        require(extended>100&&Double.isFinite(extended));
        close(extended,(5*53+1)*Math.log(2)/Math.log(5));
        double longer=NexusArtifactQuality.sample(sequence(0,0,0,0,0,0,.5),1);
        require(longer>extended);
        close(NexusArtifactQuality.sample(sequence(.5),10),2*Math.log(2)/Math.log(5));
        require(NexusArtifactQuality.utilityFromQuality(101) > 0);
        require(NexusArtifactQuality.sampleFromUnit(Math.nextDown(1.0), 1) > 10);
        require(Double.isFinite(NexusArtifactQuality.sampleFromUnit(Math.nextDown(1.0),1)));
        for (int depth : new int[]{Integer.MIN_VALUE, 1, 20, Integer.MAX_VALUE})
            close(NexusArtifactQuality.sampleFromUnit(0.0, depth), 0.0);
        double previous = 0;
        for (double unit : new double[]{0, .1, .5, .9, Math.nextDown(1.0)}) {
            double first=NexusArtifactQuality.sampleFromUnit(unit,1);
            double q=NexusArtifactQuality.sampleFromUnit(unit,1_000_000);
            require(q >= previous);
            close(NexusArtifactQuality.sampleFromUnit(unit,10),2*first);
            previous=q;
        }
        for (int depth : new int[]{Integer.MIN_VALUE,1,2,10,19,100,Integer.MAX_VALUE}) {
            double multiplier=1+Math.max(0L,(long)depth-1)/9d;
            double sum=0;int samples=100_000, above=0;
            var random=new SplittableRandom(7123);
            var first=new SplittableRandom(7123);
            for(int i=0;i<samples;i++) {
                double q=NexusArtifactQuality.sample(random,depth);
                require(q>=0&&Double.isFinite(q));
                close(q,NexusArtifactQuality.sample(first,1)*multiplier);
                sum+=q;if(q>multiplier)above++;
            }
            require(Math.abs(sum/samples/multiplier-1/Math.log(5))<.01);
            require(Math.abs(above/(double)samples-.2)<.01);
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
