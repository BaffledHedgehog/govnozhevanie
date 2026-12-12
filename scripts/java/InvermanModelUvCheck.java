import com.google.gson.*;
import com.mojang.math.Quadrant;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.resources.model.cuboid.CuboidFace;
import net.minecraft.core.Direction;
import org.joml.Vector3f;
import java.nio.file.*;
import java.util.*;

/** Proves every Inverman item face against the native 26.3 Enderman cube layout. */
public final class InvermanModelUvCheck {
    record Spec(String name,int u,int v,float x,float y,float z,float dx,float dy,float dz,boolean mirror,
                float outX,float outY,float outZ,float outDx,float outDy,float outDz) {}
    static final List<Spec> SPECS=List.of(
        new Spec("inverman_head",0,0,-4,-8,-4,8,8,8,false,6,8,6,4,4,4),
        new Spec("inverman_eyes",0,0,-4,-8,-4,8,8,8,false,6,8,6,4,4,4),
        new Spec("inverman_hat",0,16,-4,-8,-4,8,8,8,false,6.25f,8.25f,6.25f,3.5f,3.5f,3.5f),
        new Spec("inverman_body",32,16,-4,0,-2,8,12,4,false,6,2,7,4,6,2),
        new Spec("inverman_right_arm",56,0,-1,-2,-1,2,30,2,false,7.5f,-6,7.5f,1,15,1),
        new Spec("inverman_left_arm",56,0,-1,-2,-1,2,30,2,true,7.5f,-6,7.5f,1,15,1),
        new Spec("inverman_right_leg",56,0,-1,0,-1,2,30,2,false,7.5f,-7,7.5f,1,15,1),
        new Spec("inverman_left_leg",56,0,-1,0,-1,2,30,2,true,7.5f,-7,7.5f,1,15,1));
    public static void main(String[] args)throws Exception {
        Path models=Path.of(args[0]); boolean write=args.length>1&&args[1].equals("--write"); int checks=0;
        for(Spec s:SPECS) {
            float deformation=s.name.equals("inverman_hat")?-0.5f:0f;
            var cube=new ModelPart.Cube(s.u,s.v,s.x,s.y,s.z,s.dx,s.dy,s.dz,deformation,deformation,deformation,s.mirror,64,32,EnumSet.allOf(Direction.class));
            Path path=models.resolve(s.name+".json");var model=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            var element=model.getAsJsonArray("elements").get(0).getAsJsonObject();
            checkGeometry(s,element);
            var min=new Vector3f(s.outX,s.outY,s.outZ);var max=new Vector3f(s.outX+s.outDx,s.outY+s.outDy,s.outZ+s.outDz);
            var faces=element.getAsJsonObject("faces");
            for(var polygon:cube.polygons) {
                var n=polygon.normal();Direction facing=Direction.getApproximateNearest(n.x(),-n.y(),-n.z());
                float[] u=new float[4],v=new float[4];
                for(int i=0;i<4;i++) {
                    var p=FaceInfo.fromFacing(facing).getVertexInfo(i).select(min,max);boolean found=false;
                    for(var vertex:polygon.vertices()) if(Math.abs(vertex.x()-(p.x-8)*2)<1e-6&&Math.abs(-vertex.y()-(p.y-8)*2)<1e-6&&Math.abs(-vertex.z()-(p.z-8)*2)<1e-6) {
                        u[i]=vertex.u()*16;v[i]=vertex.v()*16;found=true;break;
                    }
                    if(!found) throw new AssertionError("missing native corner "+s.name+" "+facing+" "+p);
                }
                var face=faces.getAsJsonObject(facing.getName());
                if(write) {
                    boolean found=false;
                    outer:for(int a=0;a<2;a++)for(int b=0;b<2;b++)for(var rotation:Quadrant.values()) {
                        var uv=new CuboidFace.UVs(a==0?low(u):high(u),b==0?low(v):high(v),a==0?high(u):low(u),b==0?high(v):low(v));
                        if(matches(uv,rotation,u,v)) {var arr=new JsonArray();for(float value:new float[]{uv.minU(),uv.minV(),uv.maxU(),uv.maxV()})arr.add(value);face.add("uv",arr);face.remove("rotation");if(rotation.ordinal()!=0)face.addProperty("rotation",rotation.ordinal()*90);found=true;break outer;}
                    }
                    if(!found)throw new AssertionError("cannot represent native UV "+s.name+" "+facing);
                }
                var uv=face.getAsJsonArray("uv");var rect=new CuboidFace.UVs(uv.get(0).getAsFloat(),uv.get(1).getAsFloat(),uv.get(2).getAsFloat(),uv.get(3).getAsFloat());
                var rotation=Quadrant.values()[face.has("rotation")?face.get("rotation").getAsInt()/90:0];
                if(!matches(rect,rotation,u,v))throw new AssertionError("native corner UV mismatch "+s.name+" "+facing+" expected="+Arrays.toString(u)+" / "+Arrays.toString(v)+" actual="+uv);
                checks++;
            }
            if(write)Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(model)+"\n");
        }
        System.out.println("Native Enderman UV PASS: "+checks+" face projections; geometry assertions passed");
    }
    static void checkGeometry(Spec s,JsonObject e) {
        var from=e.getAsJsonArray("from");var to=e.getAsJsonArray("to");float[] expected={s.outX,s.outY,s.outZ,s.outX+s.outDx,s.outY+s.outDy,s.outZ+s.outDz};
        for(int i=0;i<3;i++)if(Math.abs(from.get(i).getAsFloat()-expected[i])>1e-6||Math.abs(to.get(i).getAsFloat()-expected[i+3])>1e-6)throw new AssertionError("native half-scale geometry mismatch "+s.name);
        if(e.getAsJsonObject("faces").size()!=6)throw new AssertionError("missing native face "+s.name);
    }
    static float low(float[] a){float v=Float.POSITIVE_INFINITY;for(float x:a)v=Math.min(v,x);return v;} static float high(float[] a){float v=Float.NEGATIVE_INFINITY;for(float x:a)v=Math.max(v,x);return v;}
    static boolean matches(CuboidFace.UVs uv,Quadrant r,float[] u,float[] v){for(int i=0;i<4;i++)if(Math.abs(CuboidFace.getU(uv,r,i)*16-u[i])>1e-6||Math.abs(CuboidFace.getV(uv,r,i)*16-v[i])>1e-6)return false;return true;}
}
