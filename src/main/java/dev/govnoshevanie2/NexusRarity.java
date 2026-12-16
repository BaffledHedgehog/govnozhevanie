package dev.govnoshevanie2;

import java.util.function.DoubleSupplier;

/** Unbounded parameter draws. Large magnitudes become rarer instead of hitting a tier cap. */
public final class NexusRarity {
    private static final double WORD_LOG=53*Math.log(2);
    private NexusRarity() {}

    /** Lomax survival: P(value > x) = (1 + x/scale)^(-tail). */
    public static double sample(DoubleSupplier random,double scale,double tail) {
        if(!Double.isFinite(scale)||scale<0||!Double.isFinite(tail)||tail<=0)
            throw new IllegalArgumentException("Invalid rarity distribution");
        if(scale==0)return 0;
        double log=negativeLog(random)/tail;
        if(log<40)return Math.min(Double.MAX_VALUE,scale*Math.expm1(log));
        double resultLog=Math.log(scale)+log;
        return resultLog>=Math.log(Double.MAX_VALUE)?Double.MAX_VALUE:Math.exp(resultLog);
    }

    /** Positive geometric count. Only the native signed-int representation limits it. */
    public static int count(DoubleSupplier random,double continuation) {
        if(!(continuation>0&&continuation<1))throw new IllegalArgumentException("Invalid continuation");
        double value=Math.floor(negativeLog(random)/-Math.log(continuation));
        return value>=Integer.MAX_VALUE-1.0?Integer.MAX_VALUE:1+(int)value;
    }

    /** Zero words extend the tail, avoiding a ceiling imposed by a single 53-bit draw. */
    static double negativeLog(DoubleSupplier random) {
        double offset=0;
        for(;;) {
            double unit=random.getAsDouble();
            if(!(unit>=0&&unit<1))throw new IllegalArgumentException("Random draw outside [0,1)");
            if(unit>0)return Math.min(Double.MAX_VALUE,offset-Math.log(unit));
            double next=offset+WORD_LOG;
            if(!Double.isFinite(next)||next==offset)return Double.MAX_VALUE;
            offset=next;
        }
    }
}
