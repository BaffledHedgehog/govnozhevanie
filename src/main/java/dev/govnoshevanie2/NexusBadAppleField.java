package dev.govnoshevanie2;

import java.io.*;

/** Immutable signed-distance noise field reconstructed from the authored silhouette frames.
 * It controls terrain density before block generation; it never places picture blocks. */
final class NexusBadAppleField {
    private static final int WIDTH=76,HEIGHT=57,FRAMES=48;
    private static final float[][] FIELDS;
    private static final int[] PIVOTS;
    static {
        FIELDS=new float[FRAMES][];PIVOTS=new int[FRAMES];
        try(var raw=NexusBadAppleField.class.getResourceAsStream("/govnoshevanie2/nexus_badapple.bin")){
            if(raw==null)throw new IOException("Missing Nexus terrain silhouette source");
            var input=new DataInputStream(raw);
            if(input.readInt()!=0x4e584241||input.readInt()!=WIDTH||input.readInt()!=HEIGHT||input.readInt()!=FRAMES)throw new IOException("Invalid Nexus silhouette header");
            int count=WIDTH*HEIGHT,stride=(count+7)/8;
            for(int f=0;f<FRAMES;f++){
                byte[] packed=input.readNBytes(stride);if(packed.length!=stride)throw new EOFException();
                float[] inside=new float[count],outside=new float[count];
                for(int i=0;i<count;i++){boolean white=(packed[i>>>3]&(1<<(i&7)))!=0;inside[i]=white?1000:0;outside[i]=white?0:1000;}
                distance(inside);distance(outside);
                float[] field=new float[count];int pivot=0;
                for(int i=0;i<count;i++){field[i]=inside[i]-outside[i];if(field[i]>field[pivot])pivot=i;}
                FIELDS[f]=field;PIVOTS[f]=pivot;
            }
            if(input.read()!=-1)throw new IOException("Trailing Nexus silhouette data");
        }catch(IOException error){throw new ExceptionInInitializerError(error);}
    }
    private NexusBadAppleField(){}
    private static void distance(float[] d){
        for(int y=0;y<HEIGHT;y++)for(int x=0;x<WIDTH;x++){
            int i=y*WIDTH+x;
            if(x>0)d[i]=Math.min(d[i],d[i-1]+1);if(y>0)d[i]=Math.min(d[i],d[i-WIDTH]+1);
            if(x>0&&y>0)d[i]=Math.min(d[i],d[i-WIDTH-1]+1.414214f);
            if(x+1<WIDTH&&y>0)d[i]=Math.min(d[i],d[i-WIDTH+1]+1.414214f);
        }
        for(int y=HEIGHT-1;y>=0;y--)for(int x=WIDTH-1;x>=0;x--){
            int i=y*WIDTH+x;
            if(x+1<WIDTH)d[i]=Math.min(d[i],d[i+1]+1);if(y+1<HEIGHT)d[i]=Math.min(d[i],d[i+WIDTH]+1);
            if(x+1<WIDTH&&y+1<HEIGHT)d[i]=Math.min(d[i],d[i+WIDTH+1]+1.414214f);
            if(x>0&&y+1<HEIGHT)d[i]=Math.min(d[i],d[i+WIDTH-1]+1.414214f);
        }
    }
    static int frame(long seed,int cellX,int cellZ){return Math.floorMod((int)NexusTerrainRules.mix(seed+cellX*0x632be59bd9b4e019L+cellZ*0x9e3779b97f4a7c15L),FRAMES);}
    static double sample(int frame,double x,double z){
        double u=Math.max(0,Math.min(WIDTH-1.00001,x*(WIDTH-1))),v=Math.max(0,Math.min(HEIGHT-1.00001,z*(HEIGHT-1)));
        int ix=(int)u,iz=(int)v;u-=ix;v-=iz;float[] d=FIELDS[frame];int p=iz*WIDTH+ix;
        return ((d[p]*(1-u)+d[p+1]*u)*(1-v)+(d[p+WIDTH]*(1-u)+d[p+WIDTH+1]*u)*v)/8.;
    }
    static double pivotX(int frame){return (PIVOTS[frame]%WIDTH+.5)/WIDTH;}
    static double pivotZ(int frame){return (PIVOTS[frame]/WIDTH+.5)/HEIGHT;}
}
