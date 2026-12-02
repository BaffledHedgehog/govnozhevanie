package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Immutable compiled Blockbench rig; per-entity players own all mutable pose buffers. */
public final class RigAnimation {
    private static final float DEG=(float)(Math.PI/180);
    final Bone[] bones;
    private final Map<String,Integer> indices=new HashMap<>();
    private final Map<String,Clip> clips=new HashMap<>();

    private RigAnimation(JsonObject data){
        JsonArray definitions=data.getAsJsonArray("bones");
        bones=new Bone[definitions.size()];
        for(int i=0;i<bones.length;i++){
            JsonObject definition=definitions.get(i).getAsJsonObject();
            String name=definition.get("name").getAsString();int parent=definition.get("parent").getAsInt();
            if(parent>=i||parent< -1||indices.put(name,i)!=null)throw new IllegalArgumentException("Invalid rig hierarchy: "+name);
            JsonObject joint=definition.has("joint")?definition.getAsJsonObject("joint"):null;
            bones[i]=new Bone(name,parent,vector(definition.getAsJsonArray("pivot")),
                    vector(definition.getAsJsonArray("rotation")),
                    definition.has("modelOffset")?vector(definition.getAsJsonArray("modelOffset")):new Vector3f(),
                    joint==null?new Vector3f():vector(joint.getAsJsonArray("root")),
                    joint==null?new Quaternionf():euler(vector(joint.getAsJsonArray("rotation")),new Quaternionf()),
                    joint==null?0:joint.get("length").getAsFloat());
        }
        for(var entry:data.getAsJsonObject("clips").entrySet()){
            JsonObject value=entry.getValue().getAsJsonObject();var tracks=value.getAsJsonArray("tracks");
            Track[] parsed=new Track[tracks.size()];
            for(int i=0;i<parsed.length;i++){
                JsonObject track=tracks.get(i).getAsJsonObject();int bone=track.get("bone").getAsInt();
                if(bone<0||bone>=bones.length)throw new IllegalArgumentException("Invalid animation bone");
                parsed[i]=new Track(bone,keys(track,"position"),keys(track,"rotation"),keys(track,"scale"));
            }
            clips.put(entry.getKey(),new Clip(value.get("length").getAsFloat(),
                    value.get("loop").getAsString().equals("loop"),parsed));
        }
    }
    public static RigAnimation load(String path){
        try(var stream=RigAnimation.class.getResourceAsStream(path)){
            if(stream==null)throw new IllegalArgumentException("Missing animation rig: "+path);
            return new RigAnimation(JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject());
        }catch(java.io.IOException e){throw new IllegalStateException("Cannot read animation rig: "+path,e);}
    }
    public int index(String name){
        Integer index=indices.get(name);if(index==null)throw new IllegalArgumentException("Missing rig bone: "+name);return index;
    }
    public float duration(String clip){return clips.get(clip).length;}
    public Frame frame(){return new Frame(bones.length);}
    public void bind(Frame frame){
        for(int i=0;i<bones.length;i++){
            frame.position[i].set(bones[i].pivot);euler(bones[i].rotation,frame.rotation[i]);frame.scale[i].set(1);
        }
    }
    public void sample(String name,float time,Frame frame){
        Clip clip=clips.get(name);if(clip==null)throw new IllegalArgumentException("Missing animation clip: "+name);
        bind(frame);
        float at=clip.loop&&clip.length>0?Math.max(0,time)%clip.length:Math.max(0,Math.min(time,clip.length));
        for(Track track:clip.tracks){
            int bone=track.bone;
            interpolate(track.position,at,frame.scratch.set(0));frame.position[bone].add(frame.scratch);
            interpolate(track.rotation,at,frame.scratch.set(0));frame.scratch.add(bones[bone].rotation);
            euler(frame.scratch,frame.rotation[bone]);
            interpolate(track.scale,at,frame.scale[bone].set(1));
        }
    }
    public void forward(Frame frame){for(int i=0;i<bones.length;i++)forward(frame,i);}
    private void forward(Frame frame,int i){
        int parent=bones[i].parent;
        if(parent<0){frame.worldPosition[i].set(frame.position[i]);frame.worldRotation[i].set(frame.rotation[i]);frame.worldScale[i].set(frame.scale[i]);}
        else{
            frame.worldPosition[i].set(frame.position[i]).mul(frame.worldScale[parent]).rotate(frame.worldRotation[parent]).add(frame.worldPosition[parent]);
            frame.worldRotation[i].set(frame.worldRotation[parent]).mul(frame.rotation[i]);
            frame.worldScale[i].set(frame.worldScale[parent]).mul(frame.scale[i]);
        }
    }
    /** Set an absolute model-space bone while retaining the authored parent hierarchy. */
    public void world(Frame frame,int i,Vector3f position,Quaternionf rotation){
        int parent=bones[i].parent;
        if(parent<0){frame.position[i].set(position);frame.rotation[i].set(rotation);}
        else{
            frame.inverse.set(frame.worldRotation[parent]).conjugate();
            frame.position[i].set(position).sub(frame.worldPosition[parent]).rotate(frame.inverse).div(frame.worldScale[parent]);
            frame.rotation[i].set(frame.inverse).mul(rotation);
        }
        frame.scale[i].set(1);forward(frame,i);
    }
    /** Positions the actual visible root, compensating authored single-cube offsets/tilts. */
    public void segment(Frame frame,int i,Vector3f root,Quaternionf direction){
        Bone bone=bones[i];
        frame.temporaryRotation.set(bone.jointRotation).conjugate();
        frame.temporaryRotation.premul(direction);
        frame.temporaryPosition.set(bone.jointRoot).rotate(frame.temporaryRotation).negate().add(root);
        world(frame,i,frame.temporaryPosition,frame.temporaryRotation);
    }
    public static final class Frame {
        final Vector3f[] position,scale,worldPosition,worldScale;
        final Quaternionf[] rotation,worldRotation;
        final Vector3f scratch=new Vector3f(),temporaryPosition=new Vector3f();
        final Quaternionf inverse=new Quaternionf(),temporaryRotation=new Quaternionf();
        Frame(int size){
            position=vectors(size);scale=vectors(size);worldPosition=vectors(size);worldScale=vectors(size);
            rotation=quaternions(size);worldRotation=quaternions(size);
        }
        void copy(Frame other){for(int i=0;i<position.length;i++){position[i].set(other.position[i]);rotation[i].set(other.rotation[i]);scale[i].set(other.scale[i]);}}
        void mix(Frame from,Frame to,float weight){for(int i=0;i<position.length;i++){
            position[i].set(from.position[i]).lerp(to.position[i],weight);
            rotation[i].set(from.rotation[i]).slerp(to.rotation[i],weight);
            scale[i].set(from.scale[i]).lerp(to.scale[i],weight);
        }}
    }
    public final class Player {
        public final Frame target=frame(),current=frame();
        private final Frame from=frame();
        private String phase;
        private int started,lastTick=Integer.MIN_VALUE;
        private float weight=1;
        public Frame mix(String phase,int tick,int transitionTicks){
            if(lastTick==tick)return current;
            lastTick=tick;
            if(this.phase==null){current.copy(target);this.phase=phase;started=tick-transitionTicks;}
            else if(!this.phase.equals(phase)){from.copy(current);this.phase=phase;started=tick;}
            weight=Math.min(1,(tick-started+1)/(float)transitionTicks);
            if(weight>=1)current.copy(target);else current.mix(from,target,weight);
            forward(current);return current;
        }
        public float transitionWeight(){return weight;}
    }
    record Bone(String name,int parent,Vector3f pivot,Vector3f rotation,Vector3f modelOffset,
                Vector3f jointRoot,Quaternionf jointRotation,float length){}
    private record Key(float time,Vector3f value,String interpolation){}
    private record Track(int bone,Key[] position,Key[] rotation,Key[] scale){}
    private record Clip(float length,boolean loop,Track[] tracks){}
    private static Key[] keys(JsonObject object,String channel){
        if(!object.has(channel))return new Key[0];JsonArray data=object.getAsJsonArray(channel);Key[] keys=new Key[data.size()];
        for(int i=0;i<keys.length;i++){
            JsonObject key=data.get(i).getAsJsonObject();keys[i]=new Key(key.get("time").getAsFloat(),
                    vector(key.getAsJsonArray("value")),key.get("interpolation").getAsString());
        }return keys;
    }
    private static void interpolate(Key[] keys,float time,Vector3f out){
        if(keys.length==0)return;
        if(time<=keys[0].time){out.set(keys[0].value);return;}
        int last=keys.length-1;
        if(time>=keys[last].time){out.set(keys[last].value);return;}
        int low=0,high=last;
        while(high-low>1){int mid=(low+high)>>>1;if(keys[mid].time<=time)low=mid;else high=mid;}
        Key a=keys[low],b=keys[high];float f=(time-a.time)/(b.time-a.time);
        if(a.interpolation.equals("step")){out.set(a.value);return;}
        if(a.interpolation.equals("catmullrom")||b.interpolation.equals("catmullrom")){
            Vector3f p=keys[Math.max(0,low-1)].value,q=keys[Math.min(last,high+1)].value;
            out.set(catmull(p.x,a.value.x,b.value.x,q.x,f),catmull(p.y,a.value.y,b.value.y,q.y,f),catmull(p.z,a.value.z,b.value.z,q.z,f));
        }else out.set(a.value).lerp(b.value,f);
    }
    private static float catmull(float p,float a,float b,float q,float t){return .5f*((2*a)+(-p+b)*t+(2*p-5*a+4*b-q)*t*t+(-p+3*a-3*b+q)*t*t*t);}
    private static Quaternionf euler(Vector3f degrees,Quaternionf output){return output.rotationZYX(degrees.z*DEG,degrees.y*DEG,degrees.x*DEG);}
    private static Vector3f vector(JsonArray array){return new Vector3f(array.get(0).getAsFloat(),array.get(1).getAsFloat(),array.get(2).getAsFloat());}
    private static Vector3f[] vectors(int size){Vector3f[] out=new Vector3f[size];for(int i=0;i<size;i++)out[i]=new Vector3f();return out;}
    private static Quaternionf[] quaternions(int size){Quaternionf[] out=new Quaternionf[size];for(int i=0;i<size;i++)out[i]=new Quaternionf();return out;}
}
