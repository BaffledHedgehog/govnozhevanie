package dev.govnoshevanie2.beamprobe;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Framebuffer captures only; does not activate a window or inject operating-system input. */
public final class LaserBloomRegressionClient implements ClientModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private final String[] scenes=System.getProperty("gv2.bloomScenes","natural,mid,near,dark,far,oblique,seam,vertical,glass,covered,negative,thunder-in,thunder-out").split(",");
    private int ticks,stage,age,authAge;private boolean auth,done;
    private final Map<String,Object> results=new LinkedHashMap<>();
    private net.minecraft.client.resources.sounds.SoundInstance thunder;private int thunderCount;private float thunderRange;
    private boolean listening;
    private int motionSamples;private double motionError;
    private final Set<String> motionAnchors=new HashSet<>();
    private static LaserBloomRegressionClient instance;
    private boolean samplingMotion;
    private int renderFrames,frameSamples;private double frameError;
    private static Vec3 expectedCenter(Vec3 actual){return new Vec3(-1792+512*Math.rint((actual.x+1792)/512),203.1,12);}
    public void onInitializeClient(){instance=this;ClientTickEvents.END_CLIENT_TICK.register(mc->{try{
        if(done)return;if(++ticks>2400)throw new AssertionError("client timeout");
        if(mc.getCurrentServer()!=null)mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(mc.player==null||mc.level==null||mc.gui.screen()!=null||mc.gui.overlay()!=null)return;
        if(!listening){listening=true;mc.getSoundManager().addListener((sound,event,range)->{
            if(sound.getIdentifier().toString().equals("minecraft:entity.lightning_bolt.thunder")){thunder=sound;thunderCount++;thunderRange=range;}
        });}
        if(!auth){mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");mc.player.connection.sendCommand("login gv2-isolated-render");auth=true;return;}
        if(++authAge<50)return;
        int index=stage/3; if(index>=scenes.length){finish(mc,null);return;}
        String scene=scenes[index];
        if(stage%3==0){if(scene.equals("natural"))results.put("natural_post_effect",String.valueOf(GameRenderer.END_OF_FRAME_POST_EFFECT));else GameRenderer.END_OF_FRAME_POST_EFFECT=scene.equals("negative")?Identifier.fromNamespaceAndPath("gv2_bloom_server","mask"):Identifier.withDefaultNamespace("end_of_frame");Files.writeString(work.resolve("request.txt"),scene);stage++;age=0;return;}
        if(!Files.exists(work.resolve("ready.txt"))||!Files.readString(work.resolve("ready.txt")).equals(scene))return;
        Vec3 look=scene.equals("seam")?new Vec3(2000,206,16):scene.equals("vertical")?new Vec3(0,203,12):new Vec3(0,202.5,12);
        Vec3 delta=look.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance())));mc.player.setOldRot();
        if(scene.equals("sensor-motion")) {
            if(++age<40)return;
            samplingMotion=true;
            for(var entity:mc.level.entitiesForRendering())if(entity instanceof net.minecraft.world.entity.Display.ItemDisplay display
                    &&display.itemRenderState()!=null&&display.renderState()!=null) {
                var data=display.itemRenderState().itemStack().get(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA);
                if(data==null||data.colors().isEmpty()||(data.colors().getFirst()>>>16&255)!=248)continue;
                motionAnchors.add(display.blockPosition().toString());
                for(float partial:new float[]{0f,.5f,1f}) {
                    net.minecraft.client.renderer.entity.EntityRenderer renderer=mc.getEntityRenderDispatcher().getRenderer(display);
                    var state=(net.minecraft.client.renderer.entity.state.DisplayEntityRenderState)renderer.createRenderState(display,partial);
                    var translation=state.renderState.transformation().get(state.interpolationProgress).translation();
                    var actual=new Vec3(state.x+translation.x(),state.y+translation.y(),state.z+translation.z());
                    double error=actual.distanceTo(expectedCenter(actual));
                    motionError=Math.max(motionError,error);motionSamples++;
                    if(error>.003)throw new AssertionError("sensor world center shifted during a section rebase: "+error+" partial="+partial);
                }
            }
            if(age<640)return;
            if(motionSamples<200||motionAnchors.size()<4)throw new AssertionError("insufficient moving sensor coverage: "+motionSamples+" / "+motionAnchors);
            Screenshot.grab(mc.gameDirectory,System.getProperty("gv2.bloomLabel","current")+"-sensor-motion.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
            samplingMotion=false;
            if(renderFrames<300)throw new AssertionError("insufficient render frame coverage: "+renderFrames);
            results.put("sensor-motion",Map.of("samples",motionSamples,"max_world_error",motionError,"anchors",motionAnchors,
                    "render_frames",renderFrames,"frame_samples",frameSamples,"max_frame_error",frameError));
            stage=(index+1)*3;age=0;return;
        }
        if(++age<35)return;
        if(stage%3==1){
            if(scene.equals("natural")){
                var displays=new ArrayList<String>();
                for(var entity:mc.level.entitiesForRendering())if(entity instanceof net.minecraft.world.entity.Display.ItemDisplay display&&display.itemRenderState()!=null){
                    var item=display.itemRenderState().itemStack();
                    displays.add(item.get(net.minecraft.core.component.DataComponents.ITEM_MODEL)+" "+item.get(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA));
                }
                results.put("display_materials",displays);
            }
            if(scene.equals("thunder-in")){
                if(thunder==null||thunderCount!=1||thunder.getVolume()!=10000||!mc.getSoundManager().isActive(thunder))throw new AssertionError("thunder not active/audible at 999 blocks");
                results.put("thunder",Map.of("volume",thunder.getVolume(),"range",thunderRange,"active",true,"distance",mc.player.position().distanceTo(new Vec3(thunder.getX(),thunder.getY(),thunder.getZ()))));
            }
            if(scene.equals("thunder-out")&&thunderCount!=1)throw new AssertionError("thunder leaked outside 1000 blocks");
            // Metadata mask and normal composite must be captured in separate fully rendered frames.
            Screenshot.grab(mc.gameDirectory,System.getProperty("gv2.bloomLabel","current")+"-"+scene+".png",mc.gameRenderer.mainRenderTarget(),1,c->{});
            GameRenderer.END_OF_FRAME_POST_EFFECT=Identifier.fromNamespaceAndPath("gv2_bloom_server","off");stage++;age=0;
        }else{
            String name=System.getProperty("gv2.bloomLabel","current")+"-"+scene+"-raw.png";
            Screenshot.grab(mc.gameDirectory,name,mc.gameRenderer.mainRenderTarget(),1,c->{});
            results.put(scene,Map.of("position",mc.player.position().toString(),"yaw",mc.player.getYRot(),"pitch",mc.player.getXRot()));GameRenderer.END_OF_FRAME_POST_EFFECT=Identifier.withDefaultNamespace("end_of_frame");stage++;age=0;
        }
    }catch(Throwable failure){finish(mc,failure.toString());}});}
    public static void sampleFrame(Minecraft mc,float partial) {
        var probe=instance;if(probe==null||probe.done||!probe.samplingMotion||mc.level==null)return;
        try {
            probe.renderFrames++;int visible=0;
            for(var entity:mc.level.entitiesForRendering())if(entity instanceof net.minecraft.world.entity.Display.ItemDisplay display
                    &&display.itemRenderState()!=null&&display.renderState()!=null) {
                var data=display.itemRenderState().itemStack().get(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA);
                if(data==null||data.colors().isEmpty()||(data.colors().getFirst()>>>16&255)!=248)continue;
                net.minecraft.client.renderer.entity.EntityRenderer renderer=mc.getEntityRenderDispatcher().getRenderer(display);
                var state=(net.minecraft.client.renderer.entity.state.DisplayEntityRenderState)renderer.createRenderState(display,partial);
                var translation=state.renderState.transformation().get(state.interpolationProgress).translation();
                var actual=new Vec3(state.x+translation.x(),state.y+translation.y(),state.z+translation.z());
                double error=actual.distanceTo(expectedCenter(actual));
                var axis=new org.joml.Vector3f(0,0,1).mulDirection(state.renderState.transformation().get(state.interpolationProgress).getMatrix());
                error=Math.max(error,new Vec3(Math.abs(axis.x),axis.y,axis.z).distanceTo(new Vec3(512,0,0)));
                visible++;probe.frameSamples++;probe.frameError=Math.max(probe.frameError,error);
                if(error>.003) {
                    probe.results.put("motion-frame-failure",Map.of("error",error,"partial",partial,"frames",probe.renderFrames,"age",probe.age,
                            "anchor",display.position().toString(),"translation",translation.toString()));
                    Screenshot.grab(mc.gameDirectory,System.getProperty("gv2.bloomLabel","current")+"-frame-failure.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                    throw new AssertionError("sensor shifted between client ticks: "+error+" partial="+partial);
                }
            }
            if(visible<8)throw new AssertionError("sensor segments disappeared between frames: "+visible);
        }catch(Throwable failure){probe.finish(mc,failure.toString());}
    }
    private void finish(Minecraft mc,String error){done=true;results.put("error",error);results.put("ticks",ticks);try{Files.writeString(work.resolve("client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(results));}catch(Exception e){e.printStackTrace();}mc.stop();}
}
