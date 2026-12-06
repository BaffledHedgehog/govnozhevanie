package dev.govnoshevanie2;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import dev.govnoshevanie2.katanaprobe.mixin.KatanaUseInvoker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

public final class KatanaClientProbe implements ClientModInitializer {
    private static KatanaClientProbe instance;
    private final Path work=Path.of(System.getProperty("gv2.katanaWork"));
    private int age,stable,stage=-1,ticks,corrections;private boolean finished,armed,active,sampled;
    private Vec3 previous; private String hud=""; private final List<String> huds=new ArrayList<>();
    private final List<Double> steps=new ArrayList<>();private final List<Map<String,Object>> rounds=new ArrayList<>();
    @Override public void onInitializeClient(){instance=this;ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    public static void correction(){if(instance!=null&&instance.active&&Minecraft.getInstance().isSameThread())instance.corrections++;}
    public static void hud(Component text,boolean overlay){if(instance!=null&&overlay&&Minecraft.getInstance().isSameThread())instance.hud=text.getString();}
    private void tick(Minecraft c){
        if(finished)return;if(++age>3600){finish(c,"TIMEOUT");return;}
        if(c.player==null||c.level==null||c.gui.screen()!=null||c.gui.overlay()!=null)return;
        if(age%20==0)write("client-state.json",Map.of("stage",stage,"position",c.player.position().toString(),"motion",c.player.getDeltaMovement().toString(),"active",active));
        if(stage<0){if(++stable<35)return;c.player.connection.sendChat("gv2_katana_ready");stage=0;stable=0;return;}
        if(stage>=2){if(Files.exists(work.resolve("server-result.json")))finish(c,"CAPTURED");return;}
        if(sampled){if(Files.exists(work.resolve("captured-"+stage+".json"))){stage++;armed=sampled=false;stable=0;}return;}
        if(!fileStage("arm.json",stage))return;
        if(!armed){
            double y=stage==0?200:260;
            if(stage==1)c.player.setNoGravity(true);
            if(Math.abs(c.player.getX()-82.5)>.02||Math.abs(c.player.getY()-y)>.02||c.player.getDeltaMovement().horizontalDistance()>.01){stable=0;return;}
            c.player.setYRot(-90);c.player.setXRot(0);
            if(++stable<35)return;
            capture(c,"katana-ready-"+stage+".png");
            write("armed.json",Map.of("stage",stage));armed=true;
            return;
        }
        if(!active){
            if(!fileStage("go.json",stage))return;
            if(stage==1)c.player.setNoGravity(false);
            active=true;ticks=corrections=0;steps.clear();huds.clear();previous=c.player.position();
            ((KatanaUseInvoker)(Object)c).gv2$use();return;
        }
        Vec3 at=c.player.position();double dx=at.x-previous.x,dz=at.z-previous.z;steps.add(Math.sqrt(dx*dx+dz*dz));previous=at;huds.add(hud);ticks++;
        if(ticks==7)capture(c,"katana-dash-"+stage+".png");
        if(ticks<48)return;
        active=false;
        double maximum=steps.stream().mapToDouble(Double::doubleValue).max().orElse(0);
        var r=new LinkedHashMap<String,Object>();r.put("stage",stage);r.put("corrections",corrections);r.put("maximumStep",maximum);r.put("x",at.x);r.put("y",at.y);r.put("steps",List.copyOf(steps));r.put("hud",huds.stream().distinct().toList());
        rounds.add(r);write("observed.json",Map.of("stage",stage));sampled=true;
    }
    private boolean fileStage(String file,int n){try{return JsonParser.parseString(Files.readString(work.resolve(file))).getAsJsonObject().get("stage").getAsInt()==n;}catch(Exception ignored){return false;}}
    private void capture(Minecraft c,String name){Screenshot.grab(c.gameDirectory,name,c.gameRenderer.mainRenderTarget(),1,message->{});}
    private void write(String name,Object value){try{Files.writeString(work.resolve(name),new GsonBuilder().setPrettyPrinting().create().toJson(value));}catch(Exception e){throw new RuntimeException(e);}}
    private void finish(Minecraft c,String reason){
        if(finished)return;finished=true;active=false;
        boolean pass=reason.equals("CAPTURED")&&rounds.size()==2;
        if(pass){pass=rounds.stream().allMatch(r->(int)r.get("corrections")==0&&(double)r.get("maximumStep")>1.8);
            @SuppressWarnings("unchecked") var air=(List<Double>)rounds.get(1).get("steps");
            pass&=air.subList(5,35).stream().allMatch(v->v>1.75&&v<2.2);
        }
        write("client-result.json",Map.of("status",pass?"PASS":"FAIL","reason",reason,"rounds",rounds));c.stop();
    }
}
