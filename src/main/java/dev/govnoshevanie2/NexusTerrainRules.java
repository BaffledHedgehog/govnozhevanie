package dev.govnoshevanie2;

import java.util.SplittableRandom;

/** Pure, versioned density algebra. Absolute coordinates, bounded loops, no mutable caches. */
public final class NexusTerrainRules {
    public enum Family {
        ROLLING_WAVES, ALPINE_RIDGES, NEEDLE_MOUNTAINS, CANYON_LABYRINTH,
        BUTTES, TERRACE_CAKE, OVERHANG_SHELVES, GIANT_ARCHES,
        SPIRAL_STAIRS, DOUBLE_HELIX, CONCENTRIC_RINGS, RADIATING_SPOKES,
        STARBURST_SPIKES, PYRAMIDS, OCTAHEDRA, PLANETOIDS,
        HOLLOW_PLANETS, TORUS_WORLDS, LINKED_RINGS, GYROID,
        SCHWARZ_P, SCHWARZ_D, NEOVIUS, MENGER_SPONGE,
        SIERPINSKI, MANDELBROT_CLIFFS, JULIA_ISLANDS, MANDELBULB,
        APOLLONIAN_SPHERES, ROMANESCO, CRYSTAL_CAVES, HEX_COLUMNS,
        HONEYCOMB, CUBE_CHECKER, THREE_AXIS_GRID, SKYGRID,
        FLOATING_CHESSBOARD, INTERWOVEN_RIBBONS, CROSS_TUNNELS, EGG_CRATES,
        OCEAN_SWELLS, MEGA_MOUNTAINS, INFINITE_BRIDGES, BARCODE_LAYERS,
        RIPPLED_SHELLS, FRACTAL_NOISE, FAR_LANDS, STRETCHED_RIDGES,
        TWISTED_TOWERS, MOBIUS_RIBBONS, KLEIN_FOLDS, DODECA_STARS,
        DIAMOND_NETWORK, PLANE_FANS, RADIAL_BEAMS, GEOMETRIC_FOLDS,
        RECURSIVE_ZIGGURATS, SHATTERED_CHUNKS, CHUNK_WORLDS, BAD_APPLE_ISLANDS,
        BAD_APPLE_RIDGES, INVERTED_CEILING, CAULIFLOWER_ISLANDS, PEAKS_AND_CHASMS
    }
    public enum Topology { MASS, SHELL, COMPLEMENT, CARVED }
    public static final int TYPE_COUNT=64*4;
    private static final double TAU=Math.PI*2;
    private NexusTerrainRules(){}
    public record Spec(Family family,Topology topology,long seed,int minY,int height,double scale,double stretch,double amplitude,double phase){
        public Spec {
            if(family==null||topology==null||height<64||height>4064||!Double.isFinite(scale)||scale<24||scale>192
                    ||!Double.isFinite(stretch)||stretch<.2||stretch>8||!Double.isFinite(amplitude)||amplitude<.2||amplitude>3
                    ||!Double.isFinite(phase))throw new IllegalArgumentException("Invalid Nexus terrain specification");
        }
        public String id(){return family.name().toLowerCase(java.util.Locale.ROOT)+"/"+topology.name().toLowerCase(java.util.Locale.ROOT);}
        public boolean badApple(){return family==Family.BAD_APPLE_ISLANDS||family==Family.BAD_APPLE_RIDGES;}
        public boolean exactVoxels(){return family==Family.CHUNK_WORLDS||family==Family.SHATTERED_CHUNKS||family==Family.SKYGRID||family==Family.CUBE_CHECKER;}
        public int horizontalStep(){return family==Family.CHUNK_WORLDS||family==Family.SHATTERED_CHUNKS?1:exactVoxels()?2:4;}
        public int verticalStep(){return family==Family.SKYGRID||family==Family.CUBE_CHECKER?2:4;}
        public boolean flooded(){return family==Family.OCEAN_SWELLS&&topology==Topology.MASS;}
        public int anchorY(){return minY+(int)(height*.46);}
        public int anchorTop(){return anchorY()+Math.min(24,Math.max(8,height/12))-1;}
        public int anchorX(){return anchorCoordinate(true);}
        public int anchorZ(){return anchorCoordinate(false);}
        private int anchorCoordinate(boolean x){
            if(badApple()){
                int f=NexusBadAppleField.frame(seed,0,0);
                return (int)Math.round((x?NexusBadAppleField.pivotX(f)*8:NexusBadAppleField.pivotZ(f)*6)*scale);
            }
            int offset=32+(int)Math.floorMod(mix(seed+(x?3:7)),128);
            return offset>96?offset-192:offset;
        }
        public double density(int wx,int wy,int wz){
            double x=(wx+phase*13)/scale/stretch,z=(wz-phase*7)/scale;
            double y=(wy-(minY+height*.46))/scale,n=(wy-minY)/(double)height;
            double d=field(this,x,y,z,n,wx,wz);
            // These operators change connectivity rather than merely renaming seeds.
            d=switch(topology){
                case MASS->d;
                case SHELL->shellWidth(family)-Math.abs(d);
                case COMPLEMENT->Math.min(-d,.72-Math.abs(Math.sin(x*.73)+Math.sin(z*.61)+y*.28));
                case CARVED->Math.min(d,Math.abs(gyroid(x*.9,y*.8,z*.9))-.24);
            };
            if(badApple()){
                // Every topology retains the silhouette as an organic coastline constraint.
                d=Math.min(d,apple(this,wx,wz)+.12*noise(seed+19,x*3,y,z*3));
            }else{
                double dx=periodic(wx-anchorX(),192)/23.,dz=periodic(wz-anchorZ(),192)/23.;
                double dy=(wy-anchorY())/(double)Math.min(24,Math.max(8,height/12));
                d=Math.max(d,.8*(1-dx*dx-dz*dz-dy*dy));
            }
            // Reserve real air above all terrain and avoid slabs at the world limits.
            d=Math.min(d,(wy-minY-5)/8.);d=Math.min(d,(minY+height-10-wy)/8.);
            return Math.max(-12,Math.min(12,d));
        }
    }
    public static Spec create(long seed,int minY,int height){
        var r=new SplittableRandom(seed^0x4e58544552524149L);
        return new Spec(Family.values()[r.nextInt(64)],Topology.values()[r.nextInt(4)],seed,minY,height,
                Math.exp(r.nextDouble(Math.log(40),Math.log(112))),r.nextDouble(.65,3),r.nextDouble(.6,1.8),r.nextDouble(-4,4));
    }
    private static double field(Spec s,double x,double y,double z,double n,int wx,int wz){
        double a=periodic(x,4),b=periodic(y,4),c=periodic(z,4);
        boolean polar=switch(s.family){case GIANT_ARCHES,SPIRAL_STAIRS,CONCENTRIC_RINGS,RADIATING_SPOKES,STARBURST_SPIKES,TORUS_WORLDS,MOBIUS_RIBBONS,KLEIN_FOLDS,PLANE_FANS->true;default->false;};
        double r=polar?Math.hypot(a,c):0,angle=polar?Math.atan2(c,a):0;
        double h=.43-n,amp=s.amplitude;
        return switch(s.family){
            case ROLLING_WAVES->h*3+amp*(noise(s.seed,x*.7,0,z*.7)*.5+Math.sin(x+z*.5)*.18);
            case ALPINE_RIDGES->h*4+amp*(1-Math.abs(fbm(s.seed,x,0,z)))*.85-.35;
            case NEEDLE_MOUNTAINS->h*3+amp*Math.pow(Math.max(0,Math.sin(x)*Math.cos(z)),8)*2;
            case CANYON_LABYRINTH->Math.min(h*4+.65,Math.abs(noise(s.seed,x*.7,0,z*.7))-.13);
            case BUTTES->Math.min(.48-n,.35-Math.max(Math.abs(a),Math.abs(c)))*2+Math.floor(noise(s.seed,x,0,z)*3)*.06;
            case TERRACE_CAKE->h*4+Math.floor((Math.sin(x)+Math.cos(z))*(2+amp))*.18;
            case OVERHANG_SHELVES->Math.min(.85-n,Math.cos(y*2+Math.sin(x)+Math.cos(z))*.45+.1)-Math.max(0,n-.55);
            case GIANT_ARCHES->Math.min(1.05-r,Math.abs(y+.3)-Math.sqrt(Math.max(0,1-r*r))*.8+.17);
            case SPIRAL_STAIRS->Math.min(1.8-r,.22-Math.abs(periodic(y-angle*.6-r*.45,1.2)));
            case DOUBLE_HELIX->.27-Math.min(Math.hypot(a-Math.cos(y*1.6),c-Math.sin(y*1.6)),Math.hypot(a+Math.cos(y*1.6),c+Math.sin(y*1.6)));
            case CONCENTRIC_RINGS->Math.min(.22-Math.abs(periodic(r,1)),.6-Math.abs(y+Math.sin(r)*.3));
            case RADIATING_SPOKES->Math.min(.16-Math.abs(Math.sin(angle*7))*Math.min(1,r),.7-Math.abs(y));
            case STARBURST_SPIKES->Math.min(1.55-r,.1+Math.pow(Math.abs(Math.cos(angle*5)),8)-Math.abs(y)*.6);
            case PYRAMIDS->1.45-Math.max(Math.abs(a),Math.abs(c))-Math.abs(b);
            case OCTAHEDRA->1.65-Math.abs(a)-Math.abs(b)-Math.abs(c);
            case PLANETOIDS->1.1-Math.sqrt(a*a+b*b+c*c)+.12*noise(s.seed,x*3,y*3,z*3);
            case HOLLOW_PLANETS->.18-Math.abs(Math.sqrt(a*a+b*b+c*c)-1.25);
            case TORUS_WORLDS->.36-Math.hypot(r-1.1,b);
            case LINKED_RINGS->Math.max(.22-Math.hypot(Math.hypot(a,b)-1.2,c),.22-Math.hypot(Math.hypot(b,c)-1.2,a));
            case GYROID->.45-Math.abs(gyroid(x,y,z));
            case SCHWARZ_P->.4-Math.abs(Math.cos(x)+Math.cos(y)+Math.cos(z));
            case SCHWARZ_D->.28-Math.abs(Math.cos(x)*Math.cos(y)*Math.cos(z)-Math.sin(x)*Math.sin(y)*Math.sin(z));
            case NEOVIUS->.7-Math.abs(3*(Math.cos(x)+Math.cos(y)+Math.cos(z))+4*Math.cos(x)*Math.cos(y)*Math.cos(z));
            case MENGER_SPONGE->menger(a,b,c);
            case SIERPINSKI->sierpinski(a,b,c);
            case MANDELBROT_CLIFFS->h*3+(escape(a*.95-.4,c*.95,0,0)*.09-.4)*amp;
            case JULIA_ISLANDS->Math.min(escape(-.745,.186,a*.95,c*.95)*.11-.5,.8-Math.abs(y));
            case MANDELBULB->bulb(a,b,c);
            case APOLLONIAN_SPHERES->apollonian(a,b,c);
            case ROMANESCO->Math.min(.8-n,Math.cos(x*2+Math.sin(z))*Math.cos(z*2+Math.sin(x))*.5+Math.cos(y*3)*.2+h);
            case CRYSTAL_CAVES->.2-Math.abs(Math.max(Math.abs(a)+Math.abs(b)*.6,Math.abs(c)+Math.abs(b)*.6)-1.1)+.08*Math.sin(y*4);
            case HEX_COLUMNS->Math.min(.8-Math.max(Math.abs(a)*.866+Math.abs(c)*.5,Math.abs(c)),h*4+Math.floor(noise(s.seed,x,0,z)*4)*.3);
            case HONEYCOMB->Math.min(.14-Math.abs(Math.max(Math.abs(a)*.866+Math.abs(c)*.5,Math.abs(c))-.9),1.6-Math.abs(y));
            case CUBE_CHECKER->checker(x,y,z);
            case THREE_AXIS_GRID->.13-Math.min(Math.max(Math.abs(a),Math.abs(b)),Math.min(Math.max(Math.abs(a),Math.abs(c)),Math.max(Math.abs(b),Math.abs(c))));
            case SKYGRID->.13-Math.max(Math.abs(periodic(x,1)),Math.max(Math.abs(periodic(y,1)),Math.abs(periodic(z,1))));
            case FLOATING_CHESSBOARD->Math.min(.14-Math.abs(periodic(y,1.4)),((Math.floor(x)+Math.floor(z))%2==0?.4:-.4));
            case INTERWOVEN_RIBBONS->Math.max(Math.min(.17-Math.abs(y-Math.sin(x)*.6),.2-Math.abs(c)),Math.min(.17-Math.abs(y-Math.cos(z)*.6),.2-Math.abs(a)));
            case CROSS_TUNNELS->Math.min(h*4+.8,Math.min(Math.hypot(a,b),Math.min(Math.hypot(a,c),Math.hypot(b,c)))-.35);
            case EGG_CRATES->Math.cos(x*2)*Math.cos(z*2)*amp*.7+h*3+.18*Math.sin(y*2);
            case OCEAN_SWELLS->h*4+.18*Math.sin(x*.3+Math.sin(z*.5))+.14*Math.cos(z*.4);
            case MEGA_MOUNTAINS->h*2+amp*(Math.sin(x*.17)*Math.cos(z*.23)+fbm(s.seed,x*.3,y*.1,z*.3)*.5);
            case INFINITE_BRIDGES->Math.max(Math.min(.16-Math.abs(b),.18-Math.abs(c)),Math.min(.16-Math.abs(b-1),.18-Math.abs(a)));
            case BARCODE_LAYERS->Math.min(.8-Math.abs(y)*.2,.2-Math.abs(periodic(y+Math.floor(noise(s.seed,x*.3,0,z*.3)*3)*.3,.9)));
            case RIPPLED_SHELLS->.13-Math.abs(periodic(Math.sqrt(a*a+b*b+c*c)+.1*Math.sin(x*5)*Math.cos(z*5),.65));
            case FRACTAL_NOISE->h*2+fbm(s.seed,x,y,z)*amp;
            case FAR_LANDS->Math.abs(Math.sin(x*2.7)+Math.cos(z*3.1))-.72+noise(s.seed,x*.3,y*.5,z*.3)*.35;
            case STRETCHED_RIDGES->h*3+Math.sin(x*.09+noise(s.seed,0,0,z*.4))*amp+.12*Math.cos(z*4);
            case TWISTED_TOWERS->{double q=y*.6;yield .7-Math.max(Math.abs(a*Math.cos(q)-c*Math.sin(q)),Math.abs(a*Math.sin(q)+c*Math.cos(q)));}
            case MOBIUS_RIBBONS->{double q=angle/2;yield Math.min(.25-Math.abs((r-1.1)*Math.sin(q)-b*Math.cos(q)),.55-Math.abs((r-1.1)*Math.cos(q)+b*Math.sin(q)));}
            case KLEIN_FOLDS->.16-Math.abs((r-1.1)*Math.cos(angle/2)-b*Math.sin(angle/2)+.32*Math.sin(angle)*Math.cos(b));
            case DODECA_STARS->1.6-Math.max(Math.abs(a)+Math.abs(b)*1.618,Math.max(Math.abs(b)+Math.abs(c)*1.618,Math.abs(c)+Math.abs(a)*1.618));
            case DIAMOND_NETWORK->.2-Math.abs(Math.abs(a)+Math.abs(b)+Math.abs(c)-1.5);
            case PLANE_FANS->Math.min(1.7-r,.14-Math.abs(Math.sin(angle*4+y*.8))*Math.max(.3,r));
            case RADIAL_BEAMS->Math.min(.13-Math.min(Math.abs(a),Math.min(Math.abs(b),Math.abs(c))),1.7-Math.sqrt(a*a+b*b+c*c));
            case GEOMETRIC_FOLDS->h*2+.6*Math.abs(periodic(x+Math.abs(periodic(z,2)),2))-.2;
            case RECURSIVE_ZIGGURATS->Math.min(1.4-Math.max(Math.abs(a),Math.abs(c)),Math.floor((1.5-Math.max(Math.abs(a),Math.abs(c)))*4)/3-Math.abs(y));
            case SHATTERED_CHUNKS->chunk(s,wx,wz,n,true);
            case CHUNK_WORLDS->chunk(s,wx,wz,n,false);
            case BAD_APPLE_ISLANDS->Math.min(apple(s,wx,wz)+noise(s.seed,x*2,y,z*2)*.12,.8-Math.abs(y)*.6+noise(s.seed+2,x,y,z)*.15);
            case BAD_APPLE_RIDGES->h*3+apple(s,wx,wz)*amp+fbm(s.seed,x*.7,y*.3,z*.7)*.13;
            case INVERTED_CEILING->Math.min(n-.35,Math.abs(gyroid(x*.6,y*.6,z*.6))-.22);
            case CAULIFLOWER_ISLANDS->1.15-Math.sqrt(a*a+b*b+c*c)+fbm(s.seed,x*3,y*3,z*3)*.5;
            case PEAKS_AND_CHASMS->h*3+Math.tanh(Math.sin(x)*Math.cos(z)*4)*amp+noise(s.seed,x*3,y,z*3)*.15;
        };
    }
    private static double shellWidth(Family family){
        return switch(family){case MENGER_SPONGE,SIERPINSKI->.012;case MANDELBULB,APOLLONIAN_SPHERES->.018;default->.19;};
    }
    private static double checker(double x,double y,double z){
        double boundary=.5-Math.max(Math.abs(periodic(x-.5,1)),Math.max(Math.abs(periodic(y-.5,1)),Math.abs(periodic(z-.5,1))));
        return ((Math.floor(x)+Math.floor(y)+Math.floor(z))%2==0?1:-1)*boundary;
    }
    private static double chunk(Spec s,int x,int z,double n,boolean broken){
        int cx=Math.floorDiv(x,16),cz=Math.floorDiv(z,16);long h=mix(s.seed+cx*0x632be59bd9b4e019L+cz*0x9e3779b97f4a7c15L);
        double top=.14+unit(h)*.7;
        if(!broken)return (top-n)*4;
        double bottom=Math.max(.08,top-.12-unit(mix(h))* .16);
        double border=Math.min(Math.min(Math.floorMod(x,16),15-Math.floorMod(x,16)),Math.min(Math.floorMod(z,16),15-Math.floorMod(z,16)))-1;
        return Math.min(Math.min(top-n,n-bottom)*4,border*.2);
    }
    static double apple(Spec s,int x,int z){
        double px=x/(s.scale*8),pz=z/(s.scale*6);int cx=(int)Math.floor(px),cz=(int)Math.floor(pz);
        return NexusBadAppleField.sample(NexusBadAppleField.frame(s.seed,cx,cz),px-cx,pz-cz);
    }
    private static double menger(double x,double y,double z){
        double d=1.6-Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)));double scale=1;
        for(int i=0;i<4;i++){double a=Math.abs(periodic(x*scale,2)),b=Math.abs(periodic(y*scale,2)),c=Math.abs(periodic(z*scale,2));
            d=Math.min(d,(Math.max(Math.min(a,b),Math.max(Math.min(b,c),Math.min(a,c)))-.34)/scale);scale*=3;}
        return d;
    }
    private static double sierpinski(double x,double y,double z){
        for(int i=0;i<5;i++){
            if(x+y<0){double t=x;x=-y;y=-t;}if(x+z<0){double t=x;x=-z;z=-t;}if(y+z<0){double t=y;y=-z;z=-t;}
            x=x*2-1;y=y*2-1;z=z*2-1;
        }
        return (.9-Math.sqrt(x*x+y*y+z*z))/32;
    }
    private static double escape(double cx,double cz,double x,double z){
        int i=0;for(;i<18&&x*x+z*z<4;i++){double a=x*x-z*z+cx;z=2*x*z+cz;x=a;}return i;
    }
    private static double bulb(double x,double y,double z){
        double a=x,b=y,c=z,r=0,dr=1;
        for(int i=0;i<5;i++){r=Math.sqrt(a*a+b*b+c*c);if(r>2)break;if(r<1e-8){a=x+.001;b=y;c=z;continue;}
            double t=Math.acos(Math.max(-1,Math.min(1,b/r)))*6,p=Math.atan2(c,a)*6,r5=Math.pow(r,5);dr=r5*6*dr+1;double rn=r5*r;
            a=rn*Math.sin(t)*Math.cos(p)+x;b=rn*Math.cos(t)+y;c=rn*Math.sin(t)*Math.sin(p)+z;
        }
        return r>1?.04-.5*Math.log(Math.max(r,1e-8))*r/Math.max(1,dr):.15;
    }
    private static double apollonian(double x,double y,double z){
        double scale=1;
        for(int i=0;i<5;i++){x=periodic(x,2);y=periodic(y,2);z=periodic(z,2);double q=1.6/Math.max(.08,x*x+y*y+z*z);x*=q;y*=q;z*=q;scale*=q;}
        return .035-Math.sqrt(x*x+y*y+z*z)/Math.max(1,scale);
    }
    static double gyroid(double x,double y,double z){return Math.sin(x)*Math.cos(y)+Math.sin(y)*Math.cos(z)+Math.sin(z)*Math.cos(x);}
    static double periodic(double x,double period){return x-period*Math.floor(x/period+.5);}
    private static double fbm(long seed,double x,double y,double z){double sum=0,weight=.5;for(int i=0;i<4;i++){sum+=noise(seed+i*31,x,y,z)*weight;x*=2.03;y*=2.03;z*=2.03;weight*=.5;}return sum;}
    static double noise(long seed,double x,double y,double z){
        int ix=(int)Math.floor(x),iy=(int)Math.floor(y),iz=(int)Math.floor(z);x=fade(x-ix);y=fade(y-iy);z=fade(z-iz);
        double a=lerp(hash(seed,ix,iy,iz),hash(seed,ix+1,iy,iz),x),b=lerp(hash(seed,ix,iy+1,iz),hash(seed,ix+1,iy+1,iz),x);
        double c=lerp(hash(seed,ix,iy,iz+1),hash(seed,ix+1,iy,iz+1),x),d=lerp(hash(seed,ix,iy+1,iz+1),hash(seed,ix+1,iy+1,iz+1),x);
        return lerp(lerp(a,b,y),lerp(c,d,y),z);
    }
    private static double hash(long s,int x,int y,int z){return unit(mix(s+x*0x632be59bd9b4e019L+y*0x9e3779b97f4a7c15L+z*0xc2b2ae3d27d4eb4fL))*2-1;}
    static long mix(long n){n=(n^(n>>>30))*0xbf58476d1ce4e5b9L;n=(n^(n>>>27))*0x94d049bb133111ebL;return n^(n>>>31);}
    private static double unit(long n){return (n>>>11)*0x1.0p-53;}
    private static double fade(double x){return x*x*x*(x*(x*6-15)+10);}
    private static double lerp(double a,double b,double t){return a+(b-a)*t;}
}
