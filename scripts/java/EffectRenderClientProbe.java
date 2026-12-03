package dev.govnoshevanie2;

import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.nio.file.Files;
import java.nio.file.Path;

/** Captures the client's framebuffer on its private non-input desktop. */
public final class EffectRenderClientProbe implements ClientModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.effectWork"));
    private final long started=System.currentTimeMillis();
    private int ticks,stage=-1,wait;
    private boolean ready,capturing,done;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft client){
        if(done)return;
        try{
            if(++ticks>1800)throw new AssertionError("effect client timeout");
            if(client.player==null||client.level==null||client.gui.screen()!=null||client.gui.overlay()!=null)return;
            if(!ready){Files.writeString(work.resolve("effect-client-ready"),"ready");ready=true;}
            Path file=work.resolve("effect-stage.json");
            if(!Files.exists(file)||Files.getLastModifiedTime(file).toMillis()<started)return;
            var data=JsonParser.parseString(Files.readString(file)).getAsJsonObject();int current=data.get("stage").getAsInt();
            if(current!=stage){stage=current;wait=0;capturing=false;}
            if(capturing||++wait<20)return;
            capturing=true;String label=data.get("label").getAsString();
            var observed=new java.util.ArrayList<String>();
            observed.add("camera="+client.gameRenderer.mainCamera().position());
            for(var entity:client.level.entitiesForRendering()) {
                if(entity instanceof net.minecraft.world.entity.Display.ItemDisplay display)
                    observed.add("display="+display.getSlot(0).get().get(net.minecraft.core.component.DataComponents.ITEM_MODEL));
                else if(entity instanceof net.minecraft.world.entity.monster.Creeper)
                    observed.add("creeper="+entity.position()+" invisible="+entity.isInvisible());
            }
            Files.write(work.resolve("effect-observed-"+label+".txt"),observed);
            Screenshot.grab(client.gameDirectory,"effects-"+label+".png",client.gameRenderer.mainRenderTarget(),1,result->{
                try{Files.writeString(work.resolve("effect-captured-"+current),"captured");}
                catch(Exception failure){throw new RuntimeException(failure);}
                if(current==8){done=true;client.execute(()->client.stop());}
            });
        }catch(Throwable failure){failure.printStackTrace();done=true;
            try{Files.writeString(work.resolve("effect-client-error"),failure.toString());}catch(Exception ignored){}
            client.stop();}
    }
}
