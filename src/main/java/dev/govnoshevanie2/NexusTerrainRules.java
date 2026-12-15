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
        BAD_APPLE_RIDGES, INVERTED_CEILING, CAULIFLOWER_ISLANDS, PEAKS_AND_CHASMS,
        GLOBAL_LOG_SPIRAL, POLAR_CANYONS, STACKED_PLANETS, VORONOI_ISLANDS,
        QUASICRYSTAL_DUNES, TETRAHEDRAL_RIDGEWAYS, CANTOR_PILLARS, HYPERBOLIC_RIBBONS,
        FRACTAL_MANDELBROT_QUADRATIC, FRACTAL_JULIA_QUADRATIC, FRACTAL_BURNING_SHIP, FRACTAL_CELTIC_MANDELBROT,
        FRACTAL_BUFFALO_MANDELBROT, FRACTAL_PERPENDICULAR_MANDELBROT, FRACTAL_TRICORN, FRACTAL_SPIDER,
        FRACTAL_PHOENIX, FRACTAL_MULTIBROT_CUBIC, FRACTAL_MULTIBROT_QUARTIC, FRACTAL_MULTIBROT_QUINTIC,
        FRACTAL_MULTIBROT_SEXTIC, FRACTAL_MULTIBROT_OCTIC, FRACTAL_JULIA_CUBIC, FRACTAL_JULIA_QUARTIC,
        FRACTAL_JULIA_BURNING_SHIP, FRACTAL_JULIA_CELTIC, FRACTAL_JULIA_BUFFALO, FRACTAL_JULIA_PERPENDICULAR,
        FRACTAL_JULIA_TRICORN, FRACTAL_JULIA_SPIDER, FRACTAL_NOVA_QUADRATIC, FRACTAL_MAGNET_TYPE_I,
        FRACTAL_NEWTON_CUBIC, FRACTAL_NEWTON_QUARTIC, FRACTAL_NEWTON_QUINTIC, FRACTAL_NEWTON_SEXTIC,
        FRACTAL_NEWTON_OCTIC, FRACTAL_NEWTON_SINE, FRACTAL_NEWTON_COSINE, FRACTAL_NEWTON_EXPONENTIAL,
        FRACTAL_NEWTON_COSINE_SHIFT, FRACTAL_NEWTON_RATIONAL, FRACTAL_HALLEY_CUBIC, FRACTAL_HALLEY_QUARTIC,
        FRACTAL_NOVA_NEWTON, FRACTAL_NEWTON_CUBIC_COS, FRACTAL_MANDELBULB_POWER3, FRACTAL_MANDELBULB_POWER5,
        FRACTAL_MANDELBULB_POWER8, FRACTAL_MANDELBULB_POWER11, FRACTAL_MANDELBULB_TRICORN, FRACTAL_MANDELBULB_BURNING_SHIP,
        FRACTAL_MANDELBOX_CLASSIC, FRACTAL_MANDELBOX_SPHERE_FOLD, FRACTAL_MANDELBOX_TETRA_FOLD, FRACTAL_MANDELBOX_OCTAHEDRAL,
        FRACTAL_MANDELBOX_CROSS_FOLD, FRACTAL_MANDELBOX_ROTATED, FRACTAL_QUATERNION_JULIA, FRACTAL_QUATERNION_MANDELBROT,
        FRACTAL_QUATERNION_BURNING, FRACTAL_BURNING_SHIP_3D, FRACTAL_MENGER_ESCAPE, FRACTAL_SIERPINSKI_ESCAPE,
        FRACTAL_KLEINIAN_INVERSION, FRACTAL_APOLLONIAN_INVERSION, FRACTAL_OCTAHEDRAL_BULB, FRACTAL_TETRAHEDRAL_BULB,
        FRACTAL_MENGER_CUBE_SIEVE, FRACTAL_MENGER_TETRA_SIEVE, FRACTAL_MENGER_DIAGONAL_SIEVE, FRACTAL_SIERPINSKI_TETRAHEDRON,
        FRACTAL_SIERPINSKI_OCTAHEDRON, FRACTAL_SIERPINSKI_CARPET, FRACTAL_VICSEK_CROSS, FRACTAL_VICSEK_DIAGONAL,
        FRACTAL_CANTOR_DUST, FRACTAL_CANTOR_CROSS, FRACTAL_CANTOR_LADDER, FRACTAL_KOCH_SNOWFLAKE,
        FRACTAL_MOORE_CURVE, FRACTAL_KOCH_ISLAND, FRACTAL_SIERPINSKI_ARROWHEAD, FRACTAL_DRAGON_CURVE,
        FRACTAL_TWIN_DRAGON_CURVE, FRACTAL_GOSPER_ISLAND, FRACTAL_PEANO_CURVE, FRACTAL_HILBERT_CURVE,
        FRACTAL_MINKOWSKI_SAUSAGE, FRACTAL_TETRIX_PYRAMID, FRACTAL_TETRAHEDRAL_FOAM, FRACTAL_RHOMBIC_DODECA_SIEVE,
        FRACTAL_BARNSLEY_FERN, FRACTAL_CLIFFORD_ATTRACTOR, FRACTAL_DE_JONG_ATTRACTOR, FRACTAL_IKEDA_ATTRACTOR,
        FRACTAL_GINGERBREADMAN_MAP, FRACTAL_HENON_ATTRACTOR, FRACTAL_LOZI_ATTRACTOR, FRACTAL_STANDARD_MAP,
        FRACTAL_ARNOLD_CAT_MAP, FRACTAL_SINE_MAP, FRACTAL_TENT_MAP, FRACTAL_DUFFING_MAP,
        FRACTAL_CHUA_ATTRACTOR, FRACTAL_LORENZ_ATTRACTOR, FRACTAL_ROSSLER_ATTRACTOR, FRACTAL_BEDHEAD_ATTRACTOR,
        PROJECT_GEOMETRY
    }
    public enum Topology { MASS, SHELL, COMPLEMENT, CARVED }
    public static final int LEGACY_FAMILY_COUNT=64;
    public static final int PROJECT_RECIPE_COUNT=200;
    public static final int PROJECT_FAMILY_INDEX=Family.PROJECT_GEOMETRY.ordinal();
    public static final int FRACTAL_FAMILY_INDEX=Family.FRACTAL_MANDELBROT_QUADRATIC.ordinal();
    public static final int TYPE_COUNT=(PROJECT_FAMILY_INDEX+PROJECT_RECIPE_COUNT)*Topology.values().length;
    private static final double TAU=Math.PI*2;
    private NexusTerrainRules(){}
    public record Spec(Family family,Topology topology,long seed,int minY,int height,double scale,double stretch,double amplitude,double phase){
        public Spec {
            if(family==null||topology==null||height<64||height>4064||!Double.isFinite(scale)||scale<24||scale>192
                    ||!Double.isFinite(stretch)||stretch<.2||stretch>8||!Double.isFinite(amplitude)||amplitude<.2||amplitude>3
                    ||!Double.isFinite(phase))throw new IllegalArgumentException("Invalid Nexus terrain specification");
        }
        public String id(){return family==Family.PROJECT_GEOMETRY?"project/"+NexusProjectGeometry.id(seed)+"/"+topology.name().toLowerCase(java.util.Locale.ROOT)
                :family.name().toLowerCase(java.util.Locale.ROOT)+"/"+topology.name().toLowerCase(java.util.Locale.ROOT);}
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
            double d=baseDensity(this,wx,wy,wz,true);
            return Math.max(-12,Math.min(12,d));
        }
        /** Raw topology and Bad Apple field with bounds, leaving safe-arrival hills to the atlas layer. */
        public double densityWithoutAnchor(int wx,int wy,int wz){
            double d=baseDensity(this,wx,wy,wz,false);
            return Math.max(-12,Math.min(12,d));
        }
    }
    private static double baseDensity(Spec spec,int wx,int wy,int wz,boolean withAnchor){
            double x=(wx+spec.phase*13)/spec.scale/spec.stretch,z=(wz-spec.phase*7)/spec.scale;
            double y=(wy-(spec.minY+spec.height*.46))/spec.scale,n=(wy-spec.minY)/(double)spec.height;
            double d=field(spec,x,y,z,n,wx,wz);
            d=switch(spec.topology){
                case MASS->d;
                case SHELL->shellWidth(spec.family)-Math.abs(d);
                case COMPLEMENT->Math.min(-d,.72-Math.abs(Math.sin(x*.73)+Math.sin(z*.61)+y*.28));
                case CARVED->Math.min(d,Math.abs(gyroid(x*.9,y*.8,z*.9))-.24);
            };
            if(spec.badApple())d=Math.min(d,apple(spec,wx,wz)+.12*noise(spec.seed+19,x*3,y,z*3));
            else if(withAnchor){
                double dx=periodic(wx-spec.anchorX(),192)/23.,dz=periodic(wz-spec.anchorZ(),192)/23.;
                double dy=(wy-spec.anchorY())/(double)Math.min(24,Math.max(8,spec.height/12));
                d=Math.max(d,.8*(1-dx*dx-dz*dz-dy*dy));
            }
            d=Math.min(d,(wy-spec.minY-5)/8.);d=Math.min(d,(spec.minY+spec.height-10-wy)/8.);
            return d;
    }
    public static Spec create(long seed,int minY,int height){
        return create(seed,minY,height,LEGACY_FAMILY_COUNT);
    }
    public static Spec createExpanded(long seed,int minY,int height){
        var r=new SplittableRandom(seed^0x4e58544552524149L);
        int choice=r.nextInt(PROJECT_FAMILY_INDEX+PROJECT_RECIPE_COUNT);
        Family family=choice>=PROJECT_FAMILY_INDEX?Family.PROJECT_GEOMETRY:Family.values()[choice];
        return create(seed,minY,height,r,family);
    }
    private static Spec create(long seed,int minY,int height,int familyBound){
        var r=new SplittableRandom(seed^0x4e58544552524149L);
        return create(seed,minY,height,r,Family.values()[r.nextInt(familyBound)]);
    }
    private static Spec create(long seed,int minY,int height,SplittableRandom r,Family family){
        return new Spec(family,Topology.values()[r.nextInt(4)],seed,minY,height,
                Math.exp(r.nextDouble(Math.log(40),Math.log(112))),r.nextDouble(.65,3),r.nextDouble(.6,1.8),r.nextDouble(-4,4));
    }
    private static double field(Spec s,double x,double y,double z,double n,int wx,int wz){
        return fieldFor(s.family,s,x,y,z,n,wx,wz);
    }
    static double fieldFor(Family family,Spec s,double x,double y,double z,double n,int wx,int wz){
        if(family==Family.PROJECT_GEOMETRY)return NexusProjectGeometry.sample(s,x,y,z,n,wx,wz);
        if(family.ordinal()>=FRACTAL_FAMILY_INDEX)
            return NexusFractalRules.sample(family.ordinal()-FRACTAL_FAMILY_INDEX,s.seed,x,y,z,.43-n,s.amplitude);
        double a=periodic(x,4),b=periodic(y,4),c=periodic(z,4);
        boolean polar=switch(family){case GIANT_ARCHES,SPIRAL_STAIRS,CONCENTRIC_RINGS,RADIATING_SPOKES,STARBURST_SPIKES,TORUS_WORLDS,MOBIUS_RIBBONS,KLEIN_FOLDS,PLANE_FANS->true;default->false;};
        double r=polar?Math.hypot(a,c):0,angle=polar?Math.atan2(c,a):0;
        double h=.43-n,amp=s.amplitude;
        return switch(family){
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
            case GLOBAL_LOG_SPIRAL->globalLogSpiral(s,y,wx,wz,n,h);
            case POLAR_CANYONS->polarCanyons(s,wx,wz,y,n,h);
            case STACKED_PLANETS->stackedPlanets(a,b,c,y);
            case VORONOI_ISLANDS->voronoiIslands(s,x,z,n,h);
            case QUASICRYSTAL_DUNES->quasicrystalDunes(s,wx,wz,n,h);
            case TETRAHEDRAL_RIDGEWAYS->tetrahedralRidgeways(a,b,c);
            case CANTOR_PILLARS->cantorPillars(x,z,n,h);
            case HYPERBOLIC_RIBBONS->hyperbolicRibbons(a,b,c);
            default->throw new IllegalArgumentException("Family requires its dedicated field helper: "+family);
        };
    }
    /** Log-polar rotation turns ordinary continuous noise into globally winding terrain. */
    private static double globalLogSpiral(Spec s,double y,int wx,int wz,double n,double h){
        double gx=(wx+s.phase*13)/(s.scale*s.stretch),gz=(wz-s.phase*7)/s.scale;
        double radius=Math.hypot(gx,gz),angle=Math.atan2(gz,gx)-2.7*Math.log1p(radius);
        double warpedX=radius*Math.cos(angle),warpedZ=radius*Math.sin(angle);
        double arms=Math.cos(angle*7.0+.12*Math.sin(radius*.17))*Math.min(1,radius*2.0);
        double warpedNoise=fbm(s.seed+0x51ed2705L,warpedX*.55,y*.32,warpedZ*.55);
        double detail=fbm(s.seed-0x2c1b3c6dL,warpedX*1.17,y*.61,warpedZ*1.17);
        return h*2.4+s.amplitude*(warpedNoise*.72+detail*.18+arms*.32);
    }
    private static double polarCanyons(Spec s,int wx,int wz,double y,double n,double h){
        double gx=(wx+s.phase*13)/(s.scale*s.stretch),gz=(wz-s.phase*7)/s.scale;
        double radius=Math.hypot(gx,gz),angle=Math.atan2(gz,gx);
        double spokes=Math.abs(Math.sin(angle*9.0+.45*Math.log1p(radius)));
        double basins=Math.cos(radius*.19+Math.sin(angle*3.0)*.7);
        double floor=h*3.5+.32+basins*.12;
        double canyon=.18-spokes*.21;
        return Math.min(floor,canyon);
    }
    private static double stackedPlanets(double x,double y,double z,double rawY){
        double upper=Math.sqrt(x*x+(y-.92)*(y-.92)+z*z);
        double lower=Math.sqrt(x*x+(y+.92)*(y+.92)+z*z);
        double shells=Math.max(.16-Math.abs(upper-.78),.16-Math.abs(lower-.78));
        double bridge=.12-Math.abs(Math.hypot(x,z)-.48-Math.abs(Math.sin(rawY*1.3))*.22);
        return Math.max(shells,bridge);
    }
    private static double voronoiIslands(Spec s,double x,double z,double n,double h){
        int cx=(int)Math.floor(x),cz=(int)Math.floor(z);double nearest=Double.POSITIVE_INFINITY,radius=.4;
        for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
            int ix=cx+dx,iz=cz+dz;long cell=mix(s.seed+ix*0x632be59bd9b4e019L+iz*0x9e3779b97f4a7c15L);
            double sx=ix+.2+.6*unit(cell),sz=iz+.2+.6*unit(mix(cell));
            double distance=Math.hypot(x-sx,z-sz);
            if(distance<nearest){nearest=distance;radius=.28+.2*unit(mix(cell+0x51ed2705L));}
        }
        return Math.min((radius-nearest)*2.1,h*3.1+.36);
    }
    private static double quasicrystalDunes(Spec s,int wx,int wz,double n,double h){
        double x=(wx+s.phase*13)/(s.scale*s.stretch),z=(wz-s.phase*7)/s.scale;
        double wave=0;
        for(int i=0;i<5;i++){
            double angle=TAU*i/5.0+.17320508075688773;
            wave+=Math.cos((x*Math.cos(angle)+z*Math.sin(angle))*.73+i*1.618033988749895);
        }
        return h*2.2+s.amplitude*(wave*.13+Math.sin(wave*1.4)*.08);
    }
    private static double tetrahedralRidgeways(double x,double y,double z){
        double p=x+y+z,q=x+y-z,r=x-y+z,t=-x+y+z;
        return Math.max(Math.max(.16-Math.abs(p),.16-Math.abs(q)),Math.max(.16-Math.abs(r),.16-Math.abs(t)));
    }
    private static double cantorPillars(double x,double z,double n,double h){
        double px=periodic(x,2),pz=periodic(z,2),pillar=.8-Math.max(Math.abs(px),Math.abs(pz)),scale=1;
        for(int i=0;i<4;i++){
            double a=Math.abs(periodic(x*scale,2)),b=Math.abs(periodic(z*scale,2));
            if(a>.34&&b>.34)pillar=Math.min(pillar,(.78-Math.max(a,b))/scale);
            scale*=3;
        }
        return Math.min(pillar,h*3.2+.4);
    }
    private static double hyperbolicRibbons(double x,double y,double z){
        double saddle=(x*x-z*z)*.31;
        double upper=.17-Math.abs(y-saddle),lower=.17-Math.abs(y+saddle);
        return Math.max(upper,lower);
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
