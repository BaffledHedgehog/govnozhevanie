package dev.govnoshevanie2;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

public final class NexusRelicOutlierRulesTest {
    public static void run(){
        var low=NexusRelicOutlierRules.select(()->Math.nextDown(10_000d),q->q,()->{throw new AssertionError("ordinary relic consumed admission RNG");});
        require(low.generated()==1&&!low.ordinaryFallback()&&!low.acceptedOutlier(),"below-threshold candidate unchanged");
        var huge=NexusRelicOutlierRules.select(()->Double.MAX_VALUE,q->q,()->0);
        require(huge.value()==Double.MAX_VALUE&&huge.acceptedOutlier(),"admitted quality has no hard cap");
        var boundary=NexusRelicOutlierRules.select(()->10_000d,q->q,()->.1);
        require(boundary.ordinaryFallback()&&boundary.generated()==4,"threshold inclusive and .1 boundary rejected");
        var calls=new AtomicInteger();var gateCalls=new AtomicInteger();
        var firstSafe=NexusRelicOutlierRules.select(sequence(calls,20_000,9_000,1),q->q,()->{gateCalls.incrementAndGet();return .9;});
        require(firstSafe.value()==9_000&&calls.get()==2&&gateCalls.get()==1,"first complete non-OP retry wins, no weakest-candidate search");
        calls.set(0);gateCalls.set(0);
        var third=NexusRelicOutlierRules.select(sequence(calls,20_000,70_000,12),q->q,()->{gateCalls.incrementAndGet();return .9;});
        require(third.value()==12&&third.generated()==3&&gateCalls.get()==1,"retries never gain extra OP admission chances");
        calls.set(0);
        var invalid=NexusRelicOutlierRules.select(sequence(calls,9_000,8_000,7_000,6_000),q->false,q->q,()->{throw new AssertionError("over-budget candidate consumed OP admission");});
        require(invalid.ordinaryFallback()&&invalid.generated()==4,"generated floors above strict sampled/native budget must be rejected even below10000");
        int admitted=0,fallback=0,generated=0;
        for(int i=0;i<10_000;i++){
            double unit=(i+.5)/10_000;
            var selection=NexusRelicOutlierRules.select(()->70_000d,q->q,()->unit);
            if(selection.acceptedOutlier())admitted++;
            if(selection.ordinaryFallback())fallback++;
            generated+=selection.generated();
        }
        require(admitted==1_000&&fallback==9_000&&generated==37_000,"all-OP input has exactly 10% OP admission and 90% ordinary fallback, bounded four candidates");
    }
    private static Supplier<Double> sequence(AtomicInteger calls,double...values){
        return ()->{int index=calls.getAndIncrement();if(index>=values.length)throw new AssertionError("candidate budget exceeded");return values[index];};
    }
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
}
