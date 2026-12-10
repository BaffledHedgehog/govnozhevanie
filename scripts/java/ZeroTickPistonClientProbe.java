package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import java.nio.file.*;

/** Observes vanilla packet handling, never changes client blocks or piston behavior. */
public final class ZeroTickPistonClientProbe implements ClientModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.zeroTickWork"));
    private static final BlockPos PISTON=new BlockPos(8,270,24),SOURCE=PISTON.east(),DEST=SOURCE.east();
    private static final JsonObject[] cases=new JsonObject[5];
    private static final boolean[] beforeRetraction=new boolean[5];
    private static final int[] authoritativeTags=new int[5];
    private static final JsonArray states=new JsonArray();
    private static float min=1,max=0;
    private static boolean sawPush,sawPull;
    private int age,settledCase=-1,settledTicks;
    private boolean done,captured;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private static JsonObject phase(){try{return JsonParser.parseString(Files.readString(WORK.resolve("phase.json"))).getAsJsonObject();}catch(Exception ignored){return null;}}
    public static void event(ClientboundBlockEventPacket packet){
        var client=Minecraft.getInstance();if(!client.isSameThread() || client.level==null || !packet.getPos().equals(PISTON) || packet.getB0()==0)return;
        var phase=phase();if(phase==null)return;int n=phase.get("case").getAsInt();
        var target=phase.get("zero").getAsBoolean()?DEST:SOURCE;
        if(client.level.getBlockEntity(target) instanceof PistonMovingBlockEntity mover && mover.isExtending()) {
            beforeRetraction[n]=true;var state=new JsonObject();state.addProperty("case",n);state.addProperty("state_before_retraction",mover.getMovedState().toString());states.add(state);
        }
    }
    public static void tag(ClientboundBlockEntityDataPacket packet){
        var client=Minecraft.getInstance();if(!client.isSameThread() || client.level==null || !(packet.getPos().equals(SOURCE)||packet.getPos().equals(DEST)))return;
        var phase=phase();if(phase==null)return;int n=phase.get("case").getAsInt();
        if(client.level.getBlockEntity(packet.getPos()) instanceof PistonMovingBlockEntity)authoritativeTags[n]++;
    }
    private void tick(Minecraft client){
        if(done)return;
        if(++age>2400){finish(client,"timeout");return;}
        if(client.level==null)return;
        var phase=phase();if(phase==null)return;int n=phase.get("case").getAsInt();
        if(n==4)for(var pos:new BlockPos[]{SOURCE,DEST})if(client.level.getBlockEntity(pos) instanceof PistonMovingBlockEntity mover && !mover.isSourcePiston()){
            float value=mover.getProgress(1);min=Math.min(min,value);max=Math.max(max,value);
            sawPush|=mover.isExtending();sawPull|=!mover.isExtending();
            if(!captured && value>0 && value<1){captured=true;Screenshot.grab(client.gameDirectory,"zero-tick-piston-control.png",client.gameRenderer.mainRenderTarget(),1,result->{});}
        }
        if(!phase.get("phase").getAsString().equals("settled") || cases[n]!=null)return;
        if(settledCase!=n){settledCase=n;settledTicks=0;}
        if(++settledTicks<12)return;
        var target=n<4?DEST:SOURCE;var vacant=n<4?SOURCE:DEST;
        var result=new JsonObject();result.addProperty("case",n);result.addProperty("zero_tick",n<4);
        result.addProperty("server_block",phase.get("server_block").getAsString());
        result.addProperty("moving_block_before_zero_tick_retraction",beforeRetraction[n]);
        result.addProperty("authoritative_moving_tags",authoritativeTags[n]);
        boolean correct=client.level.getBlockState(target).toString().equals(phase.get("expected_final").getAsString()) && client.level.getBlockState(vacant).isAir();
        result.addProperty("final_client_blocks_match_server",correct);
        result.addProperty("passed",correct && (n<4?beforeRetraction[n]:sawPush && sawPull && max>min) && (n==0 || authoritativeTags[n]>0));
        cases[n]=result;
        try{Files.writeString(WORK.resolve("next.txt"),"next");}catch(Exception error){finish(client,error.toString());return;}
        if(n==4)finish(client,"");
    }
    private void finish(Minecraft client,String error){
        if(done)return;done=true;
        var all=new JsonArray();boolean passed=error.isEmpty();for(var result:cases){if(result!=null){all.add(result);passed&=result.get("passed").getAsBoolean();}else passed=false;}
        var result=new JsonObject();result.addProperty("passed",passed);result.addProperty("error",error);result.add("cases",all);result.add("packet_observations",states);
        result.addProperty("ordinary_push_and_pull_observed",sawPush&&sawPull);result.addProperty("ordinary_progress_min",min);result.addProperty("ordinary_progress_max",max);
        try{Files.writeString(WORK.resolve("result.json"),result.toString());}catch(Exception failure){throw new RuntimeException(failure);}
        client.execute(client::stop);
    }
}
