package dev.govnoshevanie2;

import java.util.SplittableRandom;
import java.util.function.DoubleSupplier;

public final class NexusRarityRulesTest {
    public static void run() {
        var random=new SplittableRandom(81721);
        int aboveOne=0,aboveTen=0;double sum=0;
        for(int i=0;i<200_000;i++) {
            double value=NexusRarity.sample(random::nextDouble,1,4);
            require(Double.isFinite(value)&&value>=0,"finite positive rarity draw");
            sum+=value;if(value>1)aboveOne++;if(value>10)aboveTen++;
        }
        require(aboveOne>11_000&&aboveOne<14_000,"Lomax P(X>1)=1/16");
        require(aboveTen>4&&aboveTen<30,"Lomax P(X>10)=1/14641");
        require(Math.abs(sum/200_000-1.0/3)<.02,"Lomax mean");
        double huge=NexusRarity.sample(new Tail(4),1,4);
        require(huge>1e15,"multiple zero words extend the numeric tail");
        require(NexusRarity.sample(new Tail(5),1,4)>huge,"no magnitude tier ceiling");
        require(NexusRarity.count(()->.5,.5)==2,"geometric quantile");
        require(NexusRarity.count(new Tail(4),.9)>1000,"geometric count exceeds old structural limits");
        var a=new SplittableRandom(719);var b=new SplittableRandom(719);
        for(int i=0;i<1000;i++)require(NexusRarity.sample(a::nextDouble,10,3)==NexusRarity.sample(b::nextDouble,10,3),"seed stable draws");
        System.out.println("NexusRarityRulesTest PASS: unbounded magnitude/count tails, analytic survival, mean and deterministic draws");
    }
    private static final class Tail implements DoubleSupplier {
        private int zeroes;
        Tail(int zeroes){this.zeroes=zeroes;}
        @Override public double getAsDouble(){return zeroes-->0?0:.5;}
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
