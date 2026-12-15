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
            if((version<1||version>3)||height<128||height>4064||landforms.size()<2||landforms.size()>100||caves.size()<2||caves.size()>30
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
            if(y>=caveRoof()||y<=minY+8)return at;
            if(version<=2)return (at+caves.get(layer).biomeOffset())%biomeCount();
            // Cave palettes belong around real warped caverns, not every solid
            // block between two globally horizontal height thresholds.
            int selected=layer;double strongest=caveVoid(layer,x,y,z);
            for(int i=Math.max(0,layer-1);i<=Math.min(caves.size()-1,layer+1);i++){
                double value=caveVoid(i,x,y,z);if(value>strongest){strongest=value;selected=i;}
            }
            return strongest>-.30?(at+caves.get(selected).biomeOffset())%biomeCount():at;}
        public double caveRoof(){return minY+height*(version==1&&!fork?.43:.66);}
        public int nearestLayer(double y){int lo=0,hi=caves.size()-1;
            while(lo<hi){int m=(lo+hi)/2;if(caves.get(m).center()<y)lo=m+1;else hi=m;}
            return lo>0&&Math.abs(caves.get(lo-1).center()-y)<Math.abs(caves.get(lo).center()-y)?lo-1:lo;}
        public double density(int x,int y,int z){
            double shape=densityBeforeCaves(x,y,z);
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
        /** Raw landform density before Atlas cave carving, for bounded density regression tests. */
        double densityBeforeCaves(int x,int y,int z){
            double gx=gridX(x,z),gz=gridZ(x,z);int ix=(int)Math.floor(gx),iz=(int)Math.floor(gz);
            // Blend only near the same half-cell boundaries used by surfaceBiome.
            // Averaging four unrelated shapes over an entire biome erased thin
            // fractals, grids and islands long before the decoration pass.
            double blendWidth=Math.min(.25,16/biomeScale);
            double tx=version==1?smooth(gx-ix):smooth((gx-ix-.5)/blendWidth+.5);
            double tz=version==1?smooth(gz-iz):smooth((gz-iz-.5)/blendWidth+.5);
            double shape;
            if(version==1){
                double a=landDensity(index(ix,iz),x,y,z),b=landDensity(index(ix+1,iz),x,y,z);
                double c=landDensity(index(ix,iz+1),x,y,z),d=landDensity(index(ix+1,iz+1),x,y,z);
                shape=mix(mix(a,b,tx),mix(c,d,tx),tz);
            }else{
                // Most voxels belong to one biome. Expensive fractals in the
                // three zero-weight neighbors need no sampling at all.
                shape=tz<=0?rowDensity(ix,iz,tx,x,y,z):tz>=1?rowDensity(ix,iz+1,tx,x,y,z)
                    :mix(rowDensity(ix,iz,tx,x,y,z),rowDensity(ix,iz+1,tx,x,y,z),tz);
            }
            // A genuine underground body gives even floating worlds room for independent cave floors.
            double rockRoof=version==1
                ?caveRoof()+12+(.5+.5*NexusTerrainRules.noise(seed+71,x/(biomeScale*.7),0,z/(biomeScale*.7)))*Math.min(48,height*.05)
                :minY+height*.20+(.5+.5*NexusTerrainRules.noise(seed+71,x/(biomeScale*.7),0,z/(biomeScale*.7)))*Math.min(48,height*.05);
            shape=Math.max(shape,(rockRoof-y)/32.);
            double anomaly=anomaly(x,z);
            if(anomaly>0){double p=phase(seed+33),r=Math.hypot(x,z);
                double folded=Math.sin(x/33.+p)*Math.cos(z/39.-p)+Math.sin(y/23.+r/57.);
                shape=mix(shape,Math.min(shape+.9,folded*.75+(minY+height*.8-y)/80.),anomaly);}
            return shape;
        }
        private double rowDensity(int ix,int iz,double weight,int x,int y,int z){
            return weight<=0?landDensity(index(ix,iz),x,y,z):weight>=1?landDensity(index(ix+1,iz),x,y,z)
                :mix(landDensity(index(ix,iz),x,y,z),landDensity(index(ix+1,iz),x,y,z),weight);
        }
        private double landDensity(int index,int x,int y,int z){
            var s=landforms.get(index);
            if(version>=2)return s.densityWithoutAnchor(x,y,z);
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
            if(version>=3)return volumetricCave(layer,x,y,z);
            double vertical=(c.radius()-Math.abs(y-caveCenterY(layer,x,z)))/12.;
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
        /** A height domain selects a 3-D cave network, never an extruded air sheet. */
        private double volumetricCave(int layer,int x,int y,int z){
            var c=caves.get(layer);
            double scale=22+unit(c.seed())*46;
            double u=x/scale,v=y/scale,w=z/scale,p=phase(c.seed());
            double n=NexusTerrainRules.noise(c.seed()+41,u*.7,v*.7,w*.7);
            double a=u+Math.sin(v*.71+p)*.7+n*.6;
            double b=v+Math.sin(w*.83-p)*.6+n*.5;
            double d=w+Math.sin(u*.77+p)*.7-n*.5;
            double gyroid=Math.sin(a)*Math.cos(b)+Math.sin(b)*Math.cos(d)+Math.sin(d)*Math.cos(a);
            double field=switch(c.style()){
                case 0->.31-Math.abs(gyroid); // branching, twisting galleries
                case 1->.42-Math.hypot(Math.sin(a),Math.sin(b));
                case 2->n-.43; // irregular connected chambers
                case 3->.20-Math.abs(Math.cos(a)+Math.sin(b)*Math.cos(d));
                case 4->.48-Math.hypot(Math.sin(a+b*.47),Math.sin(d-b*.61));
                case 5->.38-Math.abs(Math.cos(a)+Math.cos(b)+Math.cos(d));
                case 6->.44-Math.hypot(Math.sin(b+d*.41),Math.sin(a-d*.37));
                default->.28-Math.abs(gyroid+n*.9);
            };
            // Broad, warped envelopes taper the network; their floors do not
            // themselves carve air. Even 30 domains retain solid separators.
            double spacing=(caveRoof()-minY-24)/caves.size();
            double reach=Math.min(52,spacing*.72);
            double envelope=(reach-Math.abs(y-caveCenterY(layer,x,z)))/reach;
            return Math.min(field,envelope*.8-.08);
        }
        double caveCenterY(int layer,int x,int z){
            var c=caves.get(layer);double scale=40+unit(c.seed())*90;
            double u=x/scale,v=z/scale,p=phase(c.seed());
            // Version 2 offsets the cave center by up to two radii to avoid horizontal pancakes.
            double warp=version>=3
                ?Math.min(52,(caveRoof()-minY-24)/caves.size()*.55)
                    *(Math.sin(u*.7+p)*Math.cos(v*.8-p)*.65+NexusTerrainRules.noise(c.seed()+1,u*.6,0,v*.6)*.6)
                :version==1
                ?Math.sin(u*.7+p)*Math.cos(v*.8-p)*c.radius()*.35
                :c.radius()*(Math.sin(u*.7+p)*Math.cos(v*.8-p)*1.25
                    +NexusTerrainRules.noise(c.seed()+1,u*.35,0,v*.35)*.75);
            return c.center()+warp;
        }
        public double strataCoordinate(int x,int y,int z){return y+x*tiltX+z*tiltZ+7*Math.sin(x/173.+phase(seed))*Math.cos(z/211.);}
        public boolean supportedSurfaceWater(int x,int z,int sea){
            return sea>minY+8&&landforms.get(surfaceBiome(x,z)).flooded()&&density(x,sea-8,z)>0;
        }
    }
    public static Spec create(long seed,int minY,int height,List<String> templates){
        boolean fork=overworldFork(seed);var r=new SplittableRandom(seed^0x4e585f41544c4153L);
        var forms=new ArrayList<NexusTerrainRules.Spec>();
        for(int i=0;i<templates.size();i++){
            var s=NexusTerrainRules.createExpanded(r.nextLong(),minY,height);
            forms.add(s);
        }
        int layers=layerCount(seed);double roof=minY+height*.66,step=(roof-minY-24)/layers;
        var caves=new ArrayList<Cave>();
        for(int i=0;i<layers;i++)caves.add(new Cave(minY+14+step*(i+.5),Math.max(2,step*r.nextDouble(.12,.26)),
            Math.floorMod(i+(int)seed,8),r.nextLong(),1+r.nextInt(templates.size()-1)));
        return new Spec(3,seed,minY,height,fork,Math.exp(r.nextDouble(Math.log(128),Math.log(3072))),
            r.nextDouble(-.18,.18),r.nextDouble(-.18,.18),Math.exp(r.nextDouble(Math.log(512),Math.log(4096))),r.nextDouble(.06,.22),forms,caves);
    }
    private static double phase(long seed){return unit(seed)*Math.PI*2;}
    private static double unit(long seed){return (NexusTerrainRules.mix(seed)>>>11)*0x1.0p-53;}
    private static double periodic(double x,double period){return x-Math.floor(x/period+.5)*period;}
    private static double smooth(double x){x=Math.max(0,Math.min(1,x));return x*x*(3-2*x);}
    private static double mix(double a,double b,double t){return a+(b-a)*t;}
}
