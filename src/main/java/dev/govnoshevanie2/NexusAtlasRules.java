package dev.govnoshevanie2;

import java.util.*;

/** Versioned immutable landscape atlas. Sampling is bounded independently of biome/layer count. */
public final class NexusAtlasRules {
    private NexusAtlasRules(){}
    public static boolean overworldFork(long seed){return unit(seed^0x4e585f464f524bL)<.8;}
    public static int layerCount(long seed){return 2+(int)Math.floorMod(NexusTerrainRules.mix(seed^0x434156454c4159L),29);}
    public record Cave(double center,double radius,int style,long seed,int biomeOffset){
        public Cave{if(!Double.isFinite(center)||!Double.isFinite(radius)||radius<2||style<0||style>7)throw new IllegalArgumentException("Invalid cave layer");}
    }
    public record Spec(int version,long seed,int minY,int height,boolean fork,double biomeScale,
            double tiltX,double tiltZ,double anomalyScale,double anomalyAmount,
            List<NexusTerrainRules.Spec> landforms,List<Cave> caves){
        public Spec{
            landforms=List.copyOf(landforms);caves=List.copyOf(caves);
            if(version!=1||height<128||height>4064||landforms.size()<2||landforms.size()>100||caves.size()<2||caves.size()>30
                    ||!Double.isFinite(biomeScale)||biomeScale<96||biomeScale>4096
                    ||!Double.isFinite(tiltX)||!Double.isFinite(tiltZ)||Math.abs(tiltX)>.5||Math.abs(tiltZ)>.5
                    ||!Double.isFinite(anomalyScale)||anomalyScale<256||anomalyScale>8192
                    ||!Double.isFinite(anomalyAmount)||anomalyAmount<.02||anomalyAmount>.3)
                throw new IllegalArgumentException("Invalid Nexus atlas");
            double last=minY;
            for(var c:caves){if(c.center()<=last||c.center()+c.radius()>=minY+height)throw new IllegalArgumentException("Unordered cave layers");last=c.center();}
        }
        public int biomeCount(){return landforms.size();}
        public NexusTerrainRules.Spec anchor(){return landforms.getFirst();}
        private double gridX(double x,double z){return x/biomeScale+.17*Math.sin(z/(biomeScale*1.7)+phase(seed));}
        private double gridZ(double x,double z){return z/biomeScale+.17*Math.sin(x/(biomeScale*1.3)+phase(seed+1));}
        private int index(int x,int z){return (int)Math.floorMod(NexusTerrainRules.mix(seed+x*0x632be59bd9b4e019L+z*0x9e3779b97f4a7c15L),biomeCount());}
        public int surfaceBiome(int x,int z){return index((int)Math.floor(gridX(x,z)+.5),(int)Math.floor(gridZ(x,z)+.5));}
        public int biome(int x,int y,int z){int at=surfaceBiome(x,z),layer=nearestLayer(y);
            if(y<caveRoof()&&y>minY+8)at=(at+caves.get(layer).biomeOffset())%biomeCount();return at;}
        public double caveRoof(){return minY+height*(fork?.66:.43);}
        public int nearestLayer(double y){int lo=0,hi=caves.size()-1;
            while(lo<hi){int m=(lo+hi)/2;if(caves.get(m).center()<y)lo=m+1;else hi=m;}
            return lo>0&&Math.abs(caves.get(lo-1).center()-y)<Math.abs(caves.get(lo).center()-y)?lo-1:lo;}
        public double density(int x,int y,int z){
            double gx=gridX(x,z),gz=gridZ(x,z);int ix=(int)Math.floor(gx),iz=(int)Math.floor(gz);
            double tx=smooth(gx-ix),tz=smooth(gz-iz);
            double a=landDensity(index(ix,iz),x,y,z),b=landDensity(index(ix+1,iz),x,y,z);
            double c=landDensity(index(ix,iz+1),x,y,z),d=landDensity(index(ix+1,iz+1),x,y,z);
            double shape=mix(mix(a,b,tx),mix(c,d,tx),tz);
            // A genuine underground body gives even floating worlds room for independent cave floors.
            double rockRoof=caveRoof()+12+(.5+.5*NexusTerrainRules.noise(seed+71,x/(biomeScale*.7),0,z/(biomeScale*.7)))*Math.min(48,height*.05);
            shape=Math.max(shape,(rockRoof-y)/32.);
            double anomaly=anomaly(x,z);
            if(anomaly>0){double p=phase(seed+33),r=Math.hypot(x,z);
                double folded=Math.sin(x/33.+p)*Math.cos(z/39.-p)+Math.sin(y/23.+r/57.);
                shape=mix(shape,Math.min(shape+.9,folded*.75+(minY+height*.8-y)/80.),anomaly);}
            int l=nearestLayer(y);shape=Math.min(shape,-caveVoid(l,x,y,z));
            if(l>0)shape=Math.min(shape,-caveVoid(l-1,x,y,z));
            if(l+1<caves.size())shape=Math.min(shape,-caveVoid(l+1,x,y,z));
            if(y>minY+8&&y<caveRoof()+30){
                double scale=Math.max(128,biomeScale*.72);
                double sx=x+14*Math.sin(y/37.+phase(seed+5)),sz=z+14*Math.cos(y/43.+phase(seed+6));
                double dx=periodic(sx,scale),dz=periodic(sz,scale);
                shape=Math.min(shape,(Math.hypot(dx,dz)-(6+height*.004))/12.);
            }
            // A bounded rounded hill only affects the surface; the cave floors below remain open.
            double dx=(x-anchor().anchorX())/30.,dz=(z-anchor().anchorZ())/30.;
            double ay=minY+height*(fork?.84:.74),dy=(y-(ay-22.5))/22.5;
            shape=Math.max(shape,1-dx*dx-dz*dz-dy*dy);
            shape=Math.min(shape,(y-minY-4)/8.);shape=Math.min(shape,(minY+height-10-y)/8.);
            return Math.max(-12,Math.min(12,shape));
        }
        private double landDensity(int index,int x,int y,int z){
            var s=landforms.get(index);
            if(!fork)return s.density(x,y,z);
            double u=x/s.scale()/s.stretch(),v=z/s.scale();
            double n=NexusTerrainRules.noise(s.seed(),u*.24,0,v*.24);
            double fine=NexusTerrainRules.noise(s.seed()+3,u,0,v)*.18;
            double relief=s.amplitude()*(n+fine)*Math.min(110,height*.13);
            relief+=switch(s.family()){
                case ALPINE_RIDGES,MEGA_MOUNTAINS,NEEDLE_MOUNTAINS->Math.pow(1-Math.abs(NexusTerrainRules.noise(s.seed()+9,u*.4,0,v*.4)),3)*height*.15;
                case OCEAN_SWELLS->-height*.10;
                case TERRACE_CAKE,BUTTES->Math.floor(n*6)*9;
                case CANYON_LABYRINTH->-Math.max(0,.25-Math.abs(n))*height*.4;
                default->0;
            };
            return (minY+height*.79+relief-y)/32.;
        }
        public double anomaly(int x,int z){
            int cx=(int)Math.floor(x/anomalyScale),cz=(int)Math.floor(z/anomalyScale);
            double strongest=0;
            for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
                long h=seed+(cx+dx)*0x632be59bd9b4e019L+(cz+dz)*0x9e3779b97f4a7c15L;
                if(unit(h+17)>anomalyAmount)continue;
                double ax=(cx+dx+.2+.6*unit(h+23))*anomalyScale,az=(cz+dz+.2+.6*unit(h+31))*anomalyScale;
                double r=anomalyScale*(.12+.12*unit(h+41));
                strongest=Math.max(strongest,smooth(1-Math.hypot(x-ax,z-az)/r));
            }return strongest;
        }
        public double caveVoid(int layer,int x,int y,int z){
            var c=caves.get(layer);double scale=40+unit(c.seed())*90;
            double u=x/scale,v=z/scale,p=phase(c.seed());
            double warp=Math.sin(u*.7+p)*Math.cos(v*.8-p)*c.radius()*.35;
            double vertical=(c.radius()-Math.abs(y-c.center()-warp))/12.;
            if(vertical<-.7)return vertical;
            double pattern=switch(c.style()){
                case 0->.8; // open halls with scattered rock pillars
                case 1->.5-Math.abs(Math.sin(u)*Math.cos(v));
                case 2->Math.abs(Math.sin(u+Math.sin(v*.7)))-.22;
                case 3->.65-Math.abs(Math.cos(u)+Math.cos(v));
                case 4->.5+Math.sin(u*.6+v*.5)*.4;
                case 5->.6-Math.abs(NexusTerrainRules.noise(c.seed(),u,0,v));
                case 6->Math.max(Math.abs(Math.sin(u)),Math.abs(Math.sin(v)))-.28;
                default->.7-Math.abs(Math.sin(u)*Math.cos(v)*1.3);
            };
            // Curved rock columns break up otherwise planar halls.
            double pillars=Math.hypot(periodic(x+Math.sin(y/17.)*3,scale),periodic(z+Math.cos(y/19.)*3,scale));
            return Math.min(vertical,Math.min(pattern,(pillars-4)/12.));
        }
        public double strataCoordinate(int x,int y,int z){return y+x*tiltX+z*tiltZ+7*Math.sin(x/173.+phase(seed))*Math.cos(z/211.);}
    }
    public static Spec create(long seed,int minY,int height,List<String> templates){
        boolean fork=overworldFork(seed);var r=new SplittableRandom(seed^0x4e585f41544c4153L);
        var forms=new ArrayList<NexusTerrainRules.Spec>();
        for(int i=0;i<templates.size();i++){
            var s=NexusTerrainRules.create(r.nextLong(),minY,height);var family=s.family();
            if(fork){String name=templates.get(i);
                family=name.contains("ocean")?NexusTerrainRules.Family.OCEAN_SWELLS:
                    name.contains("peak")||name.contains("mountain")||name.contains("slope")?NexusTerrainRules.Family.ALPINE_RIDGES:
                    name.contains("badlands")?NexusTerrainRules.Family.TERRACE_CAKE:
                    name.contains("desert")?NexusTerrainRules.Family.BUTTES:NexusTerrainRules.Family.ROLLING_WAVES;
            }
            forms.add(new NexusTerrainRules.Spec(family,fork?NexusTerrainRules.Topology.MASS:s.topology(),s.seed(),minY,height,
                s.scale(),s.stretch(),s.amplitude(),s.phase()));
        }
        int layers=layerCount(seed);double roof=minY+height*(fork?.66:.43),step=(roof-minY-24)/layers;
        var caves=new ArrayList<Cave>();
        for(int i=0;i<layers;i++)caves.add(new Cave(minY+14+step*(i+.5),Math.max(3,step*r.nextDouble(.24,.37)),
            Math.floorMod(i+(int)seed,8),r.nextLong(),1+r.nextInt(templates.size()-1)));
        return new Spec(1,seed,minY,height,fork,Math.exp(r.nextDouble(Math.log(128),Math.log(3072))),
            r.nextDouble(-.18,.18),r.nextDouble(-.18,.18),Math.exp(r.nextDouble(Math.log(512),Math.log(4096))),r.nextDouble(.06,.22),forms,caves);
    }
    private static double phase(long seed){return unit(seed)*Math.PI*2;}
    private static double unit(long seed){return (NexusTerrainRules.mix(seed)>>>11)*0x1.0p-53;}
    private static double periodic(double x,double period){return x-Math.floor(x/period+.5)*period;}
    private static double smooth(double x){x=Math.max(0,Math.min(1,x));return x*x*(3-2*x);}
    private static double mix(double a,double b,double t){return a+(b-a)*t;}
}
