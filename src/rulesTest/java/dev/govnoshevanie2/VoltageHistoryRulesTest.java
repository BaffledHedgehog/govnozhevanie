package dev.govnoshevanie2;
import java.util.ArrayDeque;
import java.util.Random;
final class VoltageHistoryRulesTest {
    static void run(){
        var history=new VoltageHistory();var expected=new ArrayDeque<Integer>();var random=new Random(42);
        for(int tick=0;tick<5000;tick++){
            int value=tick<150?tick:tick<300?300-tick:tick<450?25:random.nextInt(5001);
            history.add(value);expected.addLast(value);if(expected.size()>100)expected.removeFirst();
            int min=Integer.MAX_VALUE,max=Integer.MIN_VALUE;long sum=0;
            for(int sample:expected){min=Math.min(min,sample);max=Math.max(max,sample);sum+=sample;}
            if(history.min()!=min||history.max()!=max||Math.abs(history.average()-(double)sum/expected.size())>1e-9)
                throw new AssertionError("Voltage history mismatch at tick "+tick);
        }
        System.out.println("VoltageHistoryRulesTest PASS: warmup, rising, falling, constant, mixed and wrapped 100-tick windows.");
    }
}
