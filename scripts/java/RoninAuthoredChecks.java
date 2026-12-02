package dev.govnoshevanie2;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Quaternionf;

/** Native rig regression and a bounded FK sample for comparison with the editor. */
public final class RoninAuthoredChecks {
    public static List<String> verify(Path output) throws Exception {
        RigAnimation rig=RoninPresentation.RIG;
        int body=rig.index("body");
        var player=rig.new Player();rig.bind(player.target);player.mix("a",0,4);
        var restRotation=new Quaternionf(player.target.rotation[body]);
        for(int tick=1;tick<=4;tick++){
            rig.bind(player.target);player.target.position[body].x+=4;
            player.target.rotation[body].rotateY((float)Math.PI/2);
            var actual=player.mix("b",tick,4);
            require(Math.abs(player.transitionWeight()-tick/4f)<1e-6,"four-tick blend weight");
            require(Math.abs(actual.position[body].x-rig.bones[body].pivot().x-tick)<1e-5,"four-tick blend translation");
            var expected=new Quaternionf(restRotation).rotateY(tick/4f*(float)Math.PI/2);
            require(Math.abs(actual.rotation[body].dot(expected))>.99999f,"four-tick shortest quaternion blend");
        }
        var interrupted=rig.new Player();rig.bind(interrupted.target);interrupted.mix("a",10,4);
        for(int tick=11;tick<=12;tick++){
            rig.bind(interrupted.target);interrupted.target.position[body].x+=8;interrupted.mix("b",tick,4);
        }
        rig.bind(interrupted.target);var mixed=interrupted.mix("c",13,4);
        require(Math.abs(mixed.position[body].x-rig.bones[body].pivot().x-3)<1e-5,"interrupted blend starts at the displayed mixed pose");
        float weight=interrupted.transitionWeight();interrupted.mix("c",13,4);
        require(weight==interrupted.transitionWeight(),"one animation advance per entity tick");
        var clips=new LinkedHashMap<String,Object>();var frame=rig.frame();int count=0;
        for(String clip:List.of("idle","draw","stance","slash","dash_prepare","dash","storm","run","melee","sheath")){
            var samples=new ArrayList<Object>();
            for(float time:new float[]{0,rig.duration(clip)*.5f,Math.max(0,rig.duration(clip)-.05f)}){
                rig.sample(clip,time,frame);rig.forward(frame);
                var bones=new LinkedHashMap<String,Object>();
                for(int i=0;i<rig.bones.length;i++){
                    var p=frame.worldPosition[i];var q=frame.worldRotation[i];
                    bones.put(rig.bones[i].name(),Map.of("position",new float[]{p.x,p.y,p.z},"rotation",new float[]{q.x,q.y,q.z,q.w}));count++;
                }
                samples.add(Map.of("time",time,"bones",bones));
            }
            clips.put(clip,samples);
        }
        Files.writeString(output,new Gson().toJson(Map.of("clips",clips)));
        return List.of("authored rig: 10 clips / "+count+" FK samples", "phase transitions: four ticks, exact completion and interrupted blend continuity");
    }
    private static void require(boolean passed,String label){if(!passed)throw new AssertionError(label);}
}
