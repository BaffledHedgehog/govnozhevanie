import com.google.gson.*;
import com.mojang.math.Quadrant;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.resources.model.cuboid.CuboidFace;
import net.minecraft.core.Direction;
import org.joml.Vector3f;
import java.nio.file.*;
import java.util.*;

/** Compares item face UVs vertex by vertex with the native Ghast cube.
 * LivingEntityRenderer converts Y-down and north/front to Y-up south/front;
 * the item display cancels its own extra Y rotation in DarkstPresentation. */
public final class DarkstModelUvCheck {
    public static void main(String[] args)throws Exception {
        Path models=Path.of(args[0]); boolean write=args.length>1&&args[1].equals("--write");
        int checks=0;
        for(int length:new int[]{0,8,9,10,11,12,13,14}) {
            var cube=length==0?new ModelPart.Cube(0,0,-8,-8,-8,16,16,16,0,0,0,false,64,32,EnumSet.allOf(Direction.class))
                    :new ModelPart.Cube(0,0,-1,0,-1,2,length,2,0,0,0,false,64,32,EnumSet.allOf(Direction.class));
            for(String name:length==0?List.of("darkst_body","darkst_body_charging"):List.of("darkst_tentacle_"+length)) {
                Path path=models.resolve(name+".json");var model=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                var element=model.getAsJsonArray("elements").get(0).getAsJsonObject();
                var min=length==0?new Vector3f(-8):new Vector3f(-1,-length,-1);
                var max=length==0?new Vector3f(8):new Vector3f(1,0,1);
                for(var polygon:cube.polygons) {
                    var n=polygon.normal();Direction facing=Direction.getApproximateNearest(n.x(),-n.y(),-n.z());
                    float[] u=new float[4],v=new float[4];
                    for(int i=0;i<4;i++) {
                        var p=FaceInfo.fromFacing(facing).getVertexInfo(i).select(min,max);boolean found=false;
                        for(var vertex:polygon.vertices())if(Math.abs(vertex.x()-p.x)<1e-6&&Math.abs(-vertex.y()-p.y)<1e-6&&Math.abs(-vertex.z()-p.z)<1e-6) {
                            u[i]=vertex.u()*16;v[i]=vertex.v()*16;found=true;break;
                        }
                        if(!found)throw new AssertionError("missing native corner "+name+" "+facing+" "+p);
                    }
                    var face=element.getAsJsonObject("faces").getAsJsonObject(facing.getName());
                    if(write) {
                        boolean found=false;
                        outer:for(int a=0;a<2;a++)for(int b=0;b<2;b++)for(var rotation:Quadrant.values()) {
                            var uv=new CuboidFace.UVs(a==0?low(u):high(u),b==0?low(v):high(v),a==0?high(u):low(u),b==0?high(v):low(v));
                            if(matches(uv,rotation,u,v)) {
                                var arr=new JsonArray();for(float value:new float[]{uv.minU(),uv.minV(),uv.maxU(),uv.maxV()})arr.add(value);
                                face.add("uv",arr);face.remove("rotation");if(rotation.ordinal()!=0)face.addProperty("rotation",rotation.ordinal()*90);
                                found=true;break outer;
                            }
                        }
                        if(!found)throw new AssertionError("native face cannot be represented "+name+" "+facing+" "+Arrays.toString(u)+" / "+Arrays.toString(v));
                    }
                    var uv=face.getAsJsonArray("uv");var rect=new CuboidFace.UVs(uv.get(0).getAsFloat(),uv.get(1).getAsFloat(),uv.get(2).getAsFloat(),uv.get(3).getAsFloat());
                    var rotation=Quadrant.values()[face.has("rotation")?face.get("rotation").getAsInt()/90:0];
                    if(!matches(rect,rotation,u,v))throw new AssertionError("native vertex UV mismatch "+name+" "+facing+" expected="+Arrays.toString(u)+" / "+Arrays.toString(v)+" actual="+uv);
                    checks++;
                }
                if(write)Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(model)+"\n");
            }
        }
        System.out.println("Native Darkst UV PASS: "+checks+" face projections, native corner coordinates and upright front");
    }
    static float low(float[] values){float r=Float.POSITIVE_INFINITY;for(float v:values)r=Math.min(r,v);return r;}
    static float high(float[] values){float r=Float.NEGATIVE_INFINITY;for(float v:values)r=Math.max(r,v);return r;}
    static boolean matches(CuboidFace.UVs uv,Quadrant rotation,float[] u,float[] v){for(int i=0;i<4;i++)if(Math.abs(CuboidFace.getU(uv,rotation,i)*16-u[i])>1e-6||Math.abs(CuboidFace.getV(uv,rotation,i)*16-v[i])>1e-6)return false;return true;}
}
