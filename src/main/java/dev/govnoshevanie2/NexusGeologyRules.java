package dev.govnoshevanie2;

/** Immutable volumetric rock domains; horizontal strata are one of eight styles. */
public final class NexusGeologyRules {
    public enum Style { MASSIVE,PATCHES,VEINS,BRECCIA,INCLUSIONS,GEODES,FAULTS,STRATA }
    private static final Style[] STYLES=Style.values();
    private NexusGeologyRules(){}
    public static Style style(long seed){return STYLES[(int)Math.floorMod(NexusTerrainRules.mix(seed^0x47454f4c4f4759L),STYLES.length)];}
    public static int index(long seed,int width,int size,int x,int y,int z){
        if(size<1||width<3)throw new IllegalArgumentException("Invalid geological palette");
        if(size==1)return 0;
        double scale=Math.max(18,width*2.7),u=x/scale,v=y/scale,w=z/scale;
        double n=NexusTerrainRules.noise(seed+11,u,v,w);
        int rock=switch(style(seed)){
            case MASSIVE -> n>.48?1:n<-.58?2:0;
            case PATCHES -> (int)Math.floor((n+1)*1.5);
            case VEINS -> {
                double vein=Math.sin(u*1.7+n*2)*Math.cos(v*1.3)+Math.sin(v*1.3)*Math.cos(w*1.5)+Math.sin(w*1.5)*Math.cos(u*1.7);
                yield Math.abs(vein)<.18?1:n>.58?2:0;
            }
            case BRECCIA -> {
                long cx=(long)Math.floor(u+n*.42),cy=(long)Math.floor(v+n*.37),cz=(long)Math.floor(w+n*.39);
                yield (int)Math.floorMod(NexusTerrainRules.mix(seed+cx*0x632be59bd9b4e019L+cy*0x94d049bb133111ebL+cz*0x9e3779b97f4a7c15L),size);
            }
            case INCLUSIONS -> {
                double pocket=NexusTerrainRules.noise(seed+53,u*2.3,v*2.3,w*2.3);
                yield n>.25&&pocket>.16?1:n<-.28&&pocket<-.15?2:0;
            }
            case GEODES -> {
                double dx=periodic(u+n*.22,4),dy=periodic(v+n*.22,4),dz=periodic(w+n*.22,4);
                double r=Math.sqrt(dx*dx+dy*dy+dz*dz);
                yield r<.65?2:r<1.05?1:0;
            }
            case FAULTS -> (int)Math.floor(u*.73+v*.19+w*.61+n*3.1);
            case STRATA -> (int)Math.floor((y+x*.13+z*.08+n*width*.7)/width);
        };
        return Math.floorMod(rock,size);
    }
    private static double periodic(double coordinate,double period){return coordinate-Math.floor(coordinate/period+.5)*period;}
}
