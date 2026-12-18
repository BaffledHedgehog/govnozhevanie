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
    private int age,settle,stage,oldFov;
    private boolean started,captured,requested,finished;
    private final List<Map<String,Object>> frames=new ArrayList<>();
    private final List<Map<String,Object>> audioResults=new ArrayList<>();
    private final List<Map<String,Object>> heard=new java.util.concurrent.CopyOnWriteArrayList<>();
    private int listeningCase=-1,audioAge;
    private double soundX,soundY,soundZ;
    private net.minecraft.client.sounds.SoundEventListener soundListener;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft client) {
        try {
            if(finished){if(Files.exists(WORK.resolve("server-result.json"))){client.options.fov().set(oldFov);client.stop();}return;}
            if(++age>3000)throw new AssertionError("meteor client timed out");
            if(client.player==null||client.level==null||client.gui.overlay()!=null)return;
            var phaseData=JsonParser.parseString(Files.readString(WORK.resolve("phase.json"))).getAsJsonObject();
            var phase=phaseData.get("phase").getAsString();
            if(stage==2){audio(client,phaseData);return;}
            if(!phase.equals(stage==0?"near":"far"))return;
            if(!started){oldFov=client.options.fov().get();client.options.fov().set(30);started=true;
                soundListener=(instance,event,distance)->{
                    if(listeningCase<0 || instance.getSource()!=net.minecraft.sounds.SoundSource.BLOCKS)return;
                    var selected=instance.getSound();
                    if(selected==net.minecraft.client.sounds.SoundManager.EMPTY_SOUND || selected==net.minecraft.client.sounds.SoundManager.INTENTIONALLY_EMPTY_SOUND)return;
                    if(Math.abs(instance.getX()-soundX)>.6||Math.abs(instance.getY()-soundY)>.6||Math.abs(instance.getZ()-soundZ)>.6)return;
                    if(heard.size()<32)heard.add(Map.of("event",instance.getIdentifier().toString(),"asset",selected.getPath().toString(),"volume",instance.getVolume(),"pitch",instance.getPitch()));
                };
                client.getSoundManager().addListener(soundListener);
            }
            if(++settle<100)return;
            Display.BlockDisplay meteor=null;
            for(var entity:client.level.entitiesForRendering())if(entity instanceof Display.BlockDisplay display && display.blockRenderState()!=null && display.blockRenderState().blockState().is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK))meteor=display;
            if(meteor==null)throw new AssertionError("distant production meteor display missing");
            var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,client.level.registryAccess());meteor.saveWithoutId(output);var nbt=output.buildResult();
            if(nbt.getFloatOr("view_range",0)!=Float.MAX_VALUE)throw new AssertionError("client view_range not maximal");
            if(meteor.blockRenderState()==null || !meteor.blockRenderState().blockState().is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK))throw new AssertionError("client display is not magma: "+nbt);
            boolean sourceAbsent=client.level.getChunkSource().getChunk(0,0,ChunkStatus.FULL,false)==null;
            if(stage==1&&!sourceAbsent)throw new AssertionError("far source chunk unexpectedly native FULL");
            String name=stage==0?"meteor-near.png":"meteor-far.png";
            if(!requested){requested=true;Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->captured=true));return;}
            if(!captured)return;
            var camera=client.gameRenderer.mainCamera();var pos=camera.position();
            frames.add(Map.of("phase",phase,"distance",new net.minecraft.world.phys.Vec3(.5,1000,.5).distanceTo(pos),"source_chunk_absent",sourceAbsent,"view_range",nbt.getFloatOr("view_range",0),"nbt",nbt.toString(),"camera",Map.of("x",pos.x,"y",pos.y,"z",pos.z,"yaw",camera.yRot(),"pitch",camera.xRot(),"fov",camera.getFov()),"screenshot",name));
            if(stage==0){Files.writeString(WORK.resolve("command.txt"),"far");stage=1;settle=0;captured=false;requested=false;}
            else{stage=2;Files.writeString(WORK.resolve("command.txt"),"sounds");}
        }catch(NoSuchFileException waiting){}
        catch(Throwable failure){try{Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",false,"error",failure.toString(),"audio",audioResults)));Files.writeString(WORK.resolve("finish"),"finish");}catch(Exception ignored){}if(soundListener!=null)client.getSoundManager().removeListener(soundListener);if(started)client.options.fov().set(oldFov);client.stop();}
    }
    private void audio(Minecraft client,JsonObject phase)throws Exception {
        String name=phase.get("phase").getAsString();
        if(name.equals("sounds_done")) {
            if(audioResults.isEmpty())throw new AssertionError("no client audio cases");
            listeningCase=-1;client.getSoundManager().removeListener(soundListener);
            Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",true,"frames",frames,"audio_passed",true,"audio",audioResults)));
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
