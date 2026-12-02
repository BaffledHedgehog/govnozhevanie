package dev.govnoshevanie2.probe;

import com.google.gson.Gson;
import dev.govnoshevanie2.Ronin;
import dev.govnoshevanie2.RoninPresentation;
import dev.govnoshevanie2.probe.mixin.RoninExportAccess;
import eu.pb4.polymer.core.api.entity.PolymerEntity;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.storage.TagValueInput;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Samples the actual server pose solver into one bounded editor input file. */
public final class RoninPoseExport {
    private static final String[] BONES={"head","body","right_upper_arm","right_lower_arm",
            "left_upper_arm","left_lower_arm","right_upper_leg","right_lower_leg","left_upper_leg","left_lower_leg"};
    public static void capture(ServerLevel level,Path output) throws Exception {
        var actor=EntityTypes.ENDERMAN.create(level,EntitySpawnReason.COMMAND);
        var nbt=new CompoundTag();Ronin.prepareSummon(nbt);
        actor.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),nbt));
        actor.snapTo(0,160,0,0,0);actor.setNoAi(true);
        Ronin.prepareTracking(actor);
        var presentation=(RoninPresentation)PolymerEntity.get(actor);
        var access=(RoninExportAccess)(Object)presentation;
        var state=Ronin.state(actor);
        var clips=new LinkedHashMap<String,Object>();
        String[] names={"idle","draw","stance","slash","dash_prepare","dash","storm","melee","run","sheath"};
        Ronin.Phase[] phases={Ronin.Phase.IDLE,Ronin.Phase.DRAW,Ronin.Phase.STANCE,Ronin.Phase.SLASH,
                Ronin.Phase.DASH_CHARGE,Ronin.Phase.DASH,Ronin.Phase.STORM,Ronin.Phase.MELEE,Ronin.Phase.CHASE,Ronin.Phase.IDLE};
        int[] lengths={40,20,60,3,20,3,118,60,40,40};
        try {
            for(int warm=0;warm<30;warm++){actor.tickCount++;access.gv2$motion().tick(actor);access.gv2$pose();}
            for(int clip=0;clip<names.length;clip++){
                var frames=new ArrayList<Object>(lengths[clip]);state.phase=phases[clip];
                for(int age=0;age<lengths[clip];age++){
                    state.age=age;actor.tickCount++;
                    if(state.phase==Ronin.Phase.CHASE||state.phase==Ronin.Phase.MELEE){
                        actor.setPos(actor.getX(),160,actor.getZ()+(state.phase==Ronin.Phase.CHASE?.3:.1));
                        access.gv2$motion().receiveMovement(actor);
                    }
                    access.gv2$motion().tick(actor);
                    state.swing=state.phase==Ronin.Phase.STORM&&age>=16?1-(age%2)*.34f:
                            state.phase==Ronin.Phase.SLASH?1:
                            state.phase==Ronin.Phase.MELEE?Math.max(0,1-(age%12)*.34f):0;
                    state.swingSide=(age-16)/2%2==0?1:-1;
                    access.gv2$pose();
                    var bones=new LinkedHashMap<String,Object>();
                    for(int i=0;i<BONES.length;i++)bones.put(BONES[i],bone(access.gv2$parts()[i]));
                    bones.put("eyes_emissive",bones.get("head"));bones.put("katana",bone(access.gv2$katana()));
                    frames.add(Map.of("time",age/20.0,"bones",bones));
                }
                clips.put(names[clip],frames);
            }
            Files.writeString(output,new Gson().toJson(Map.of("clips",clips)));
        } finally {presentation.close();state.close();actor.discard();}
    }
    private static Object bone(ItemDisplayElement display){
        var p=display.getTranslation();var q=display.getLeftRotation();
        return Map.of("position",new float[]{p.x(),p.y(),p.z()},"rotation",new float[]{q.x(),q.y(),q.z(),q.w()});
    }
}
