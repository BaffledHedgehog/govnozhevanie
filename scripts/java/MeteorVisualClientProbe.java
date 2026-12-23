package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Display;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.storage.TagValueOutput;
import java.nio.file.*;
import java.util.*;

public final class MeteorVisualClientProbe implements ClientModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.meteorClientWork"));
    private int age,settle,stage,oldFov,worldAnchorSamples,cameraMotionSamples;
    private boolean started,captured,requested,finished;
    private double fallStartY;
    private net.minecraft.client.CloudStatus savedClouds;
    private net.minecraft.client.CameraType savedCameraType;
    private final List<Map<String,Object>> frames=new ArrayList<>();
    private final List<Map<String,Object>> audioResults=new ArrayList<>();
    private final List<Map<String,Object>> heard=new java.util.concurrent.CopyOnWriteArrayList<>();
    private int listeningCase=-1,audioAge;
    private double soundX,soundY,soundZ;
    private net.minecraft.client.sounds.SoundEventListener soundListener;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft client) {
        try {
            if(finished){if(Files.exists(WORK.resolve("server-result.json"))){client.options.fov().set(oldFov);if(savedClouds!=null)client.options.cloudStatus().set(savedClouds);if(savedCameraType!=null)client.options.setCameraType(savedCameraType);client.stop();}return;}
            if(++age>3000)throw new AssertionError("meteor client timed out");
            if(client.player==null||client.level==null||client.gui.overlay()!=null)return;
            var phaseData=JsonParser.parseString(Files.readString(WORK.resolve("phase.json"))).getAsJsonObject();
            var phase=phaseData.get("phase").getAsString();
            if(stage==4){audio(client,phaseData);return;}
            if(!phase.equals(stage==0?"near":stage==1?"strafe":stage==2?"far":"fall"))return;
            if(!started){oldFov=client.options.fov().get();client.options.fov().set(30);savedClouds=client.options.cloudStatus().get();client.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);savedCameraType=client.options.getCameraType();client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);started=true;
                soundListener=(instance,event,distance)->{
                    if(listeningCase<0 || instance.getSource()!=net.minecraft.sounds.SoundSource.BLOCKS)return;
                    var selected=instance.getSound();
                    if(selected==net.minecraft.client.sounds.SoundManager.EMPTY_SOUND || selected==net.minecraft.client.sounds.SoundManager.INTENTIONALLY_EMPTY_SOUND)return;
                    if(Math.abs(instance.getX()-soundX)>.6||Math.abs(instance.getY()-soundY)>.6||Math.abs(instance.getZ()-soundZ)>.6)return;
                    if(heard.size()<32)heard.add(Map.of("event",instance.getIdentifier().toString(),"asset",selected.getPath().toString(),"volume",instance.getVolume(),"pitch",instance.getPitch()));
                };
                client.getSoundManager().addListener(soundListener);
            }
            Display.BlockDisplay meteor=null;
            for(var entity:client.level.entitiesForRendering())if(entity instanceof Display.BlockDisplay display && display.blockRenderState()!=null && display.getY()>1000)meteor=display;
            if(stage==3&&meteor!=null){
                if(fallStartY==0)fallStartY=meteor.getY();
                double dx=meteor.getX()-client.player.getX(),dz=meteor.getZ()-client.player.getZ();
                client.player.setXRot((float)-Math.toDegrees(Math.atan2(meteor.getY()-client.player.getEyeY(),Math.hypot(dx,dz))));
            }
            settle++;
            if(stage==1&&settle==1)client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            if(stage<=1&&meteor!=null){
                // Rotate only the camera while observing the native display's
                // world position; then translate the real player in the next phase.
                if(settle==20)client.player.setYRot(client.player.getYRot()+20);
                if(settle==35)client.player.setYRot(client.player.getYRot()-40);
                if(settle==50){
                    double dx=meteor.getX()-client.player.getX(),dz=meteor.getZ()-client.player.getZ();
                    // Offset the third-person view so the player's own head/body
                    // cannot cover the meteor's expected framebuffer location.
                    client.player.setYRot((float)Math.toDegrees(Math.atan2(-dx,dz))+(stage==1?15:0));
                }
                if(settle>=20&&settle<=60){
                    worldAnchor(meteor,false);cameraMotionSamples++;
                }
            }
            if(settle<100)return;
            if(meteor==null)throw new AssertionError("distant production meteor display missing");
            worldAnchor(meteor,stage==3);
            var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,client.level.registryAccess());meteor.saveWithoutId(output);var nbt=output.buildResult();
            if(nbt.getFloatOr("view_range",0)!=Float.MAX_VALUE)throw new AssertionError("client view_range not maximal");
            if(meteor.blockRenderState()==null)throw new AssertionError("client display state missing: "+nbt);
            var transformation=nbt.getCompoundOrEmpty("transformation");
            var scale=transformation.getListOrEmpty("scale");var translation=transformation.getListOrEmpty("translation");
            for(int axis=0;axis<3;axis++){
                if(scale.getFloatOr(axis,0)!=30||translation.getFloatOr(axis,0)!=-15)
                    throw new AssertionError("meteor must retain fixed 30-block world scale and centered translation: "+transformation);
            }
            if(stage==1&&Math.abs(client.player.getX()-64.5)>.1)throw new AssertionError("real player did not move laterally for world-anchor regression");
            boolean sourceAbsent=client.level.getChunkSource().getChunk(0,0,ChunkStatus.FULL,false)==null;
            if(stage==2&&sourceAbsent)throw new AssertionError("chosen source chunk was not sent");
            if(stage==3&&fallStartY-meteor.getY()<50)throw new AssertionError("client did not receive actual falling movement: "+fallStartY+" -> "+meteor.getY());
            String name=stage==0?"meteor-near.png":stage==1?"meteor-strafe.png":stage==2?"meteor-far.png":"meteor-falling.png";
            if(!requested){requested=true;Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->captured=true));return;}
            if(!captured)return;
            var camera=client.gameRenderer.mainCamera();var pos=camera.position();
            if(stage==1&&pos.distanceTo(client.player.getEyePosition())<3)throw new AssertionError("third-person camera did not move independently of the player's eye");
            frames.add(Map.of("phase",phase,"distance",new net.minecraft.world.phys.Vec3(.5,5000,.5).distanceTo(pos),"source_chunk_absent",sourceAbsent,"view_range",nbt.getFloatOr("view_range",0),"nbt",nbt.toString(),"display_world_position",Map.of("x",meteor.getX(),"y",meteor.getY(),"z",meteor.getZ()),"camera",Map.of("x",pos.x,"y",pos.y,"z",pos.z,"yaw",camera.yRot(),"pitch",camera.xRot(),"fov",camera.getFov()),"camera_type",client.options.getCameraType().toString(),"screenshot",name));
            if(stage==1)client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            if(stage<3){String command=stage==0?"strafe":stage==1?"far":"fall";stage++;Files.writeString(WORK.resolve("command.txt"),command);settle=0;captured=false;requested=false;}
            else{stage=4;Files.writeString(WORK.resolve("command.txt"),"sounds");}
        }catch(NoSuchFileException waiting){}
        catch(Throwable failure){try{Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",false,"error",failure.toString(),"audio",audioResults)));Files.writeString(WORK.resolve("finish"),"finish");}catch(Exception ignored){}if(soundListener!=null)client.getSoundManager().removeListener(soundListener);if(started)client.options.fov().set(oldFov);if(savedCameraType!=null)client.options.setCameraType(savedCameraType);client.stop();}
    }
    private void worldAnchor(Display.BlockDisplay meteor,boolean falling){
        if(Math.abs(meteor.getX()-.5)>.01||Math.abs(meteor.getZ()-.5)>.01||!falling&&Math.abs(meteor.getY()-5000)>.1)
            throw new AssertionError("meteor followed camera/player instead of its actual world coordinate: "+meteor.position());
        worldAnchorSamples++;
    }
    private void audio(Minecraft client,JsonObject phase)throws Exception {
        String name=phase.get("phase").getAsString();
        if(name.equals("sounds_done")) {
            if(audioResults.isEmpty())throw new AssertionError("no client audio cases");
            listeningCase=-1;client.getSoundManager().removeListener(soundListener);
            if(cameraMotionSamples<80)throw new AssertionError("camera movement world-anchor coverage missing: "+cameraMotionSamples);
            Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",true,"frames",frames,"world_anchor_samples",worldAnchorSamples,"camera_motion_samples",cameraMotionSamples,"audio_passed",true,"audio",audioResults)));
            Files.writeString(WORK.resolve("command.txt"),"complete");finished=true;return;
        }
        if(!name.equals("sounds"))return;
        int index=phase.get("case").getAsInt();
        if(index!=listeningCase) {
            var position=phase.getAsJsonArray("position");soundX=position.get(0).getAsDouble();soundY=position.get(1).getAsDouble();soundZ=position.get(2).getAsDouble();
            heard.clear();listeningCase=index;audioAge=0;Files.writeString(WORK.resolve("command.txt"),"sound-ready:"+index);return;
        }
        if(++audioAge!=30)return;
        String expected=phase.get("expected").getAsString();var observed=List.copyOf(heard);
        if(observed.size()!=1 || !observed.getFirst().get("event").equals(expected))throw new AssertionError("client audio "+phase.get("name")+" expected exactly "+expected+", observed "+observed);
        var result=new LinkedHashMap<String,Object>();result.put("case",phase.get("name").getAsString());result.put("expected",expected);result.put("original",phase.get("original").getAsString());result.put("observed",observed);audioResults.add(result);
        Files.writeString(WORK.resolve("command.txt"),"sound-next:"+index);
    }
}
