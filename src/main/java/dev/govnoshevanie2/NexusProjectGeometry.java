package dev.govnoshevanie2;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Versioned, immutable volume recipes inspired by independently documented generators. */
public final class NexusProjectGeometry {
    public static final int COUNT=200;
    private enum Warp { NONE,LOG_SPIRAL,TWIST,RIPPLE,SHEAR }
    private enum Detail { NONE,ARCHES,CANYONS,CELLS,TERRACES,TUNNELS,ISLANDS,RIDGES }
    private record Recipe(String id,NexusTerrainRules.Family base,Warp warp,Detail detail,
                          double frequency,double verticalScale,double amplitude,double blend){}
    private static final List<Recipe> RECIPES=load();
    private NexusProjectGeometry(){}
    private static List<Recipe> load(){
        try(var stream=NexusProjectGeometry.class.getResourceAsStream("/govnoshevanie2/nexus_project_geometry_v1.tsv")){
            if(stream==null)throw new IOException("Missing Nexus geometry catalogue");
            var result=new ArrayList<Recipe>(COUNT);var ids=new HashSet<String>();
            try(var input=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))){
                for(String line;(line=input.readLine())!=null;){
                    if(line.isBlank()||line.startsWith("#"))continue;
                    String[] row=line.split("\t",-1);if(row.length!=8)throw new IOException("Invalid Nexus geometry row");
                    if(!row[0].matches("[a-z0-9][a-z0-9_.-]*")||!ids.add(row[0]))throw new IOException("Duplicate/invalid Nexus source ID");
                    var base=NexusTerrainRules.Family.valueOf(row[1]);
                    // Source recipes may never recurse into this catalogue or the fractal dispatcher.
                    if(base.ordinal()>=72)throw new IOException("Unsupported Nexus source base");
                    result.add(new Recipe(row[0],base,Warp.valueOf(row[2]),Detail.valueOf(row[3]),
                        bounded(row[4],.5,3),bounded(row[5],.5,2),bounded(row[6],.5,2),bounded(row[7],.08,.65)));
                }
            }
            if(result.size()!=COUNT)throw new IOException("Expected 200 independently sourced Nexus recipes");
            return List.copyOf(result);
        }catch(IOException|IllegalArgumentException failure){throw new ExceptionInInitializerError(failure);}
    }
    private static double bounded(String text,double low,double high)throws IOException{
        double value=Double.parseDouble(text);
        if(!Double.isFinite(value)||value<low||value>high)throw new IOException("Invalid Nexus source recipe parameter");
        return value;
    }
    public static int index(long seed){return (int)Math.floorMod(NexusTerrainRules.mix(seed^0x50524f4a454354L),COUNT);}
    public static String id(long seed){return RECIPES.get(index(seed)).id();}
    public static String idAt(int index){return RECIPES.get(index).id();}
    static double sample(NexusTerrainRules.Spec spec,double x,double y,double z,double n,int wx,int wz){
        return sampleAt(index(spec.seed()),spec,x,y,z,n,wx,wz);
    }
    static double sampleAt(int index,NexusTerrainRules.Spec spec,double x,double y,double z,double n,int wx,int wz){
        var recipe=RECIPES.get(index);double originalX=x,originalZ=z;
        switch(recipe.warp()){
            case NONE->{}
            case LOG_SPIRAL->{
                double angle=.8*recipe.frequency()*Math.log1p(Math.hypot(x,z));
                double cs=Math.cos(angle),sn=Math.sin(angle);x=originalX*cs-originalZ*sn;z=originalX*sn+originalZ*cs;
            }
            case TWIST->{double angle=y*.48,cs=Math.cos(angle),sn=Math.sin(angle);x=originalX*cs-originalZ*sn;z=originalX*sn+originalZ*cs;}
            case RIPPLE->{x+=.38*Math.sin(originalZ*.7+y*.2);z+=.38*Math.cos(originalX*.63-y*.3);}
            case SHEAR->{x+=y*.42;z-=y*.23;}
        }
        x*=recipe.frequency();z*=recipe.frequency();y*=recipe.verticalScale();
        double base=NexusTerrainRules.fieldFor(recipe.base(),spec,x,y,z,n,wx,wz)*recipe.amplitude();
        double noise=NexusTerrainRules.noise(spec.seed()+0x69737069726564L,x*.59,y*.41,z*.67);
        double detail=switch(recipe.detail()){
            case NONE->base;
            case ARCHES->{
                double arch=Math.abs(y+.45)-Math.sqrt(Math.max(0,1.3-square(periodic(x,4))))*.72+.24;
                yield Math.min(base,arch+.18*Math.sin(z*.7));
            }
            case CANYONS->Math.min(base,Math.abs(NexusTerrainRules.noise(spec.seed()+31,x*.7,0,z*.7))-.16);
            case CELLS->{
                double box=Math.max(Math.abs(periodic(x,2)),Math.max(Math.abs(periodic(y,2)),Math.abs(periodic(z,2))));
                yield Math.min(base,Math.abs(box-.62)-.12);
            }
            case TERRACES->Math.min(base,.35-Math.abs(periodic(y+.25*noise,1.15)));
            case TUNNELS->{
                double g=Math.sin(x)*Math.cos(y)+Math.sin(y)*Math.cos(z)+Math.sin(z)*Math.cos(x);
                yield Math.min(base,Math.abs(g)-.27);
            }
            case ISLANDS->{
                double sphere=1.05-Math.sqrt(square(periodic(x,4))+square(periodic(y,3.8))+square(periodic(z,4)));
                yield Math.max(base,sphere*.7+.11*noise);
            }
            case RIDGES->base+.48*Math.pow(1-Math.abs(noise),3)-.12;
        };
        // Actual CSG cuts/unions retain topology; blending does not fill every cut back in.
        return switch(recipe.detail()){
            case ARCHES,CANYONS,CELLS,TERRACES,TUNNELS->Math.min(base,detail+recipe.blend()*.18);
            case ISLANDS->Math.max(base,detail-recipe.blend()*.18);
            default->base+(detail-base)*(.35+recipe.blend());
        };
    }
    private static double square(double value){return value*value;}
    private static double periodic(double x,double size){return x-Math.floor(x/size+.5)*size;}
}
