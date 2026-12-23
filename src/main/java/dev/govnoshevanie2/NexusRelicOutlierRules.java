package dev.govnoshevanie2;

import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

/** Creation-time rejection of practical outliers; existing items and quality values are untouched. */
public final class NexusRelicOutlierRules {
    public static final double THRESHOLD=10_000;
    public static final double ACCEPTANCE=.1;
    public static final int SAFE_RETRIES=3;
    public record Selection<T>(T value,int generated,boolean acceptedOutlier,boolean ordinaryFallback) {}
    private NexusRelicOutlierRules() {}

    public static <T> Selection<T> select(Supplier<T> generate,ToDoubleFunction<T> appraise,DoubleSupplier admission){
        return select(generate,value->true,appraise,admission);
    }
    public static <T> Selection<T> select(Supplier<T> generate,java.util.function.Predicate<T> valid,ToDoubleFunction<T> appraise,DoubleSupplier admission){
        var first=generate.get();double quality=quality(appraise.applyAsDouble(first));
        if(valid.test(first)){
            if(quality<THRESHOLD)return new Selection<>(first,1,false,false);
            double unit=admission.getAsDouble();
            if(!(unit>=0&&unit<1))throw new IllegalArgumentException("Outlier admission must be in [0,1)");
            if(unit<ACCEPTANCE)return new Selection<>(first,1,true,false);
        }
        // A retry is not another chance to admit an outlier. Repeated .1 draws would make an
        // all-outlier carrier survive 34.39% of four attempts instead of the requested 10%.
        for(int i=1;i<=SAFE_RETRIES;i++){
            var candidate=generate.get();
            if(valid.test(candidate)&&quality(appraise.applyAsDouble(candidate))<THRESHOLD)return new Selection<>(candidate,i+1,false,false);
        }
        return new Selection<>(null,1+SAFE_RETRIES,false,true);
    }
    private static double quality(double value){
        if(!Double.isFinite(value)||value<0)throw new IllegalArgumentException("Invalid final appraised quality");
        return value;
    }
}
