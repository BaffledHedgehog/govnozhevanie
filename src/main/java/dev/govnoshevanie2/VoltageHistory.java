package dev.govnoshevanie2;

/** Fixed 100-tick ring and monotonic deques: O(1), no per-tick samples allocated. */
final class VoltageHistory {
    private final int[] values=new int[100],minimum=new int[101],maximum=new int[101];
    private final long[] minTimes=new long[101],maxTimes=new long[101];
    private int cursor,count,minHead,minTail,maxHead,maxTail;private long sum,ticks;
    void add(int value){
        if(count==100)sum-=values[cursor];else count++;
        values[cursor]=value;cursor=(cursor+1)%100;sum+=value;
        while(minHead!=minTail&&minTimes[minHead]<=ticks-100)minHead=(minHead+1)%101;
        while(maxHead!=maxTail&&maxTimes[maxHead]<=ticks-100)maxHead=(maxHead+1)%101;
        while(minHead!=minTail&&minimum[(minTail+100)%101]>=value)minTail=(minTail+100)%101;
        while(maxHead!=maxTail&&maximum[(maxTail+100)%101]<=value)maxTail=(maxTail+100)%101;
        minimum[minTail]=value;minTimes[minTail]=ticks;minTail=(minTail+1)%101;
        maximum[maxTail]=value;maxTimes[maxTail]=ticks;maxTail=(maxTail+1)%101;ticks++;
    }
    int min(){return count==0?0:minimum[minHead];}int max(){return count==0?0:maximum[maxHead];}
    double average(){return count==0?0:(double)sum/count;}
}
