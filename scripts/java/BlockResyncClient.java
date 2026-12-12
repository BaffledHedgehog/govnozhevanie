package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.*;
import net.minecraft.client.multiplayer.ServerData;
import java.nio.file.*;
import java.util.*;

public final class BlockResyncClient implements ClientModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private final ArrayList<Map<String,Object>> checks=new ArrayList<>();
    private int age,authAge,index=-1,ticks;
    private boolean auth,ready,done;
    private static final BlockPos POS=new BlockPos(8,281,8);
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft mc){
        if(done){if(Files.exists(work.resolve("render-cleaned")))mc.stop();return;}
        try{
            if(++age>2400)throw new AssertionError("resync timeout");
            if(mc.getCurrentServer()!=null)mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
            if(mc.player==null||mc.level==null||mc.gui.overlay()!=null||mc.gui.screen()!=null)return;
            if(!auth){mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");mc.player.connection.sendCommand("login gv2-isolated-render");auth=true;return;}
            if(++authAge<50)return;
            if(!ready){Files.writeString(work.resolve("block-resync-ready"),"ready");Files.writeString(work.resolve("request.txt"),"0");ready=true;}
            if(!Files.exists(work.resolve("resync-case.json")))return;
            var data=JsonParser.parseString(Files.readString(work.resolve("resync-case.json"))).getAsJsonObject();
            int current=data.get("index").getAsInt();
            if(current!=index){if(current!=index+1)return;index=current;ticks=0;}
            if(!net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem()).toString().equals(data.get("item").getAsString()))return;
            if(++ticks<8)return;
            int expected=data.get("expected").getAsInt(),actual=Block.getId(mc.level.getBlockState(POS));
            if(ticks==8){
                if(actual!=expected)throw new AssertionError("initial carrier mismatch: "+data+" actual="+mc.level.getBlockState(POS));
                if(data.get("label").getAsString().endsWith("right-click"))
                    mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,new BlockHitResult(new Vec3(8.5,281.5,8),Direction.NORTH,POS,false));
                else if(data.get("label").getAsString().endsWith("left-click"))
                    mc.gameMode.startDestroyBlock(POS,Direction.NORTH);
                Files.writeString(work.resolve("resync-action.txt"),Integer.toString(index));
                return;
            }
            if(ticks<18)return;
            if(actual!=expected)throw new AssertionError("carrier changed after interaction: "+data+" actualId="+actual+" state="+mc.level.getBlockState(POS));
            checks.add(Map.of("case",data.get("label").getAsString(),"expected_state",expected,"actual_state",actual));
            if(index+1==data.get("count").getAsInt())finish(null);
            else{ticks=-100000;Files.writeString(work.resolve("request.txt"),Integer.toString(index+1));}
        }catch(Throwable failure){finish(failure.toString());}
    }
    private void finish(String error){
        done=true;
        try{var report=new LinkedHashMap<String,Object>();report.put("checks",checks);report.put("error",error);Files.writeString(work.resolve("client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));Files.writeString(work.resolve("render-client-done"),"done");}catch(Exception failure){failure.printStackTrace();}
    }
}
