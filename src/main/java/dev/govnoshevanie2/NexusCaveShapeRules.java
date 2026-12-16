package dev.govnoshevanie2;

/** One hundred bounded voxel forms. Coordinates are relative to a natural floor or ceiling. */
final class NexusCaveShapeRules {
    static final int COUNT=100,RADIUS=6,VERTICAL=12;
    static final int NONE=0,ROCK=1,FLUID=2;
    private NexusCaveShapeRules(){}

    static int family(int variant){check(variant);return variant/5;}
    static int mode(int variant){check(variant);return variant%5;}
    static boolean ceiling(int variant){int family=family(variant);return family==4||family==5;}
    static boolean lake(int variant){return family(variant)>=18;}
    // The eroded fluid footprints of small round/cross pools can coincide.
    // Distinct depth bands keep their actual carved volumes different as well.
    static int depth(int variant){return (family(variant)==19?3:1)+mode(variant)/3;}

    /** A biome/layer has four stable possible forms; individual chunks choose among those. */
    static int select(long worldSeed,long caveSeed,int biome,long chunk){
        long local=NexusTerrainRules.mix(worldSeed^NexusTerrainRules.mix(caveSeed)^biome*0x9e3779b97f4a7c15L);
        if((local&3)==0)return -1;
        long occurrence=NexusTerrainRules.mix(local^chunk^0x4341564553484150L);
        if(Math.floorMod(occurrence,5)!=0)return -1;
        int first=(int)Math.floorMod(local>>>2,COUNT);
        return (first+37*(int)((occurrence>>>8)&3))%COUNT;
    }

    static int cell(int variant,int x,int y,int z){
        int family=family(variant),mode=mode(variant);
        if(Math.abs(x)>RADIUS||Math.abs(z)>RADIUS||Math.abs(y)>VERTICAL)return NONE;
        if(family>=18){
            int radius=2+mode,depth=depth(variant);
            if(y>0||y< -depth||!lakeFootprint(family,x,z,radius))return NONE;
            if(y== -depth||!lakeFootprint(family,x-1,z,radius)||!lakeFootprint(family,x+1,z,radius)
                    ||!lakeFootprint(family,x,z-1,radius)||!lakeFootprint(family,x,z+1,radius))return ROCK;
            return FLUID;
        }
        int vertical=ceiling(variant)?-y:y;
        int height=family==6&&mode==0?5:4+2*mode,radius=2+mode/2;
        if(vertical<1||vertical>height)return NONE;
        int ax=Math.abs(x),az=Math.abs(z),r2=x*x+z*z;
        double t=(vertical-1.0)/(height-1.0);
        boolean solid=switch(family){
            // Ellipsoid, asymmetric angular rock and a tapering cone.
            case 0->r2/(double)(radius*radius)+t*t<=1;
            case 1->Math.abs(x-(vertical/3)%2)*2+az*3<=Math.max(0,3*radius-(vertical-1)*radius/height);
            case 2->r2<=square(radius*(1-t));
            // Three differently sized floor/ceiling needles, joined at their feet.
            case 3,5->cone(x,z,vertical,0,0,radius-1,height)
                    ||cone(x,z,vertical,-2,1,1,height-1)||cone(x,z,vertical,2,-1,1,height-2);
            case 4->Math.abs(x)+Math.abs(z)<=Math.max(0,radius-(vertical-1)*radius/(height-1));
            case 6->ax<=radius&&az<=radius;
            case 7->Math.max(ax,az)<=Math.max(0,radius-(vertical-1)/(2+mode/2));
            // A lintel arch and four separate square pillars.
            case 8->az<=1&&ax<=radius&&(ax>=radius-1||vertical>=height-1);
            case 9->ax==radius&&az==radius;
            // Eroded pedestal, annular tower, cross-shaped buttress and sloping ridge.
            case 10->vertical<height-2?r2<=1:r2<=square(radius)*(1-.18*(vertical-(height-2)));
            case 11->r2<=radius*radius&&r2>=(radius-1)*(radius-1);
            case 12->ax<=radius&&az<=radius&&(ax<=1||az<=1);
            case 13->ax<=radius&&az<=1&&vertical<=height-(height-1)*ax/(radius+1);
            case 14->z==0&&(x==0||x== -3&&vertical<=height-1||x==3&&vertical<=height-2
                    ||vertical==1&&ax<=3);
            // Hollow dome, leaning crystal cluster and a spine supporting stacked plates.
            case 15->{double q=r2/(double)(radius*radius)+t*t;yield q<=1&&q>=.55;}
            case 16->Math.abs(x-vertical/4)+az<=Math.max(0,2-vertical*2/height)
                    ||cone(x,z,vertical,-2,-1,1,height-2);
            case 17->x==0&&z==0||vertical%2==0&&ax<=radius&&az<=radius;
            default->false;
        };
        return solid?ROCK:NONE;
    }

    private static boolean lakeFootprint(int family,int x,int z,int radius){
        return family==18?x*x+z*z<=radius*radius:
                Math.abs(x)<=radius&&Math.abs(z)<=radius&&(Math.abs(x)<=1||Math.abs(z)<=1);
    }
    private static boolean cone(int x,int z,int y,int cx,int cz,int radius,int height){
        return y<=height&&(x-cx)*(x-cx)+(z-cz)*(z-cz)<=square(radius*(height-y)/(double)Math.max(1,height-1));
    }
    private static double square(double value){return value*value;}
    private static void check(int variant){if(variant<0||variant>=COUNT)throw new IllegalArgumentException("Cave shape index");}
}
