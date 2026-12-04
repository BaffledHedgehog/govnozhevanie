package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.server.level.*;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import java.nio.file.*;
import java.util.*;

/** Native effect updates verify overlapping stuns and cleanup after entity removal. */
public final class WeakPointEdgeProbe implements ModInitializer {
    ServerLevel world;ServerPlayer player,removed;long start,last=Long.MIN_VALUE;boolean done;
    final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            world=server.overworld();start=world.getGameTime();
            player=ProbeActors.create(world,new GameProfile(UUID.randomUUID(),"GV2WeakEdge"));player.setPos(8.5,250,8.5);
            removed=ProbeActors.create(world,new GameProfile(UUID.randomUUID(),"GV2WeakGone"));removed.setPos(9.5,250,8.5);
            WeakPoints.stun(player,60);WeakPoints.stun(removed,60);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done||player==null||last==world.getGameTime())return;last=world.getGameTime();
            try{
                long age=world.getGameTime()-start;
                // Fake actors are not in the native player tick list. Tick the real
                // LivingEntity effect implementation once per advancing world tick.
                if(age>0)player.baseTick();
                if(age==10){
                    WeakPoints.stun(player,20);
                    check(player.getEffect(MobEffects.BLINDNESS).getDuration()>=49,"shorter refresh preserves existing longer native blindness");
                    check(WeakPoints.stunned(player),"shorter refresh retains the original attribute lock");
                }
                if(age==20){WeakPoints.stun(player,80);check(player.getEffect(MobEffects.BLINDNESS).getDuration()==80,"longer refresh extends blindness together with stun");}
                if(age==30){removed.discard();player.removeEffect(MobEffects.BLINDNESS);check(WeakPoints.stunned(player),"removing vanilla blindness does not remove independent stun attributes");}
                if(age==31)check(!WeakPoints.stunned(removed)&&removed.getAttributeValue(Attributes.MOVEMENT_SPEED)>0,"entity removal releases transient stun modifiers");
                if(age==40){WeakPoints.stun(player,80);check(player.hasEffect(MobEffects.BLINDNESS),"reapplying a stun restores a cleared blindness effect");}
                if(age==119)check(WeakPoints.stunned(player)&&player.getEffect(MobEffects.BLINDNESS).getDuration()>0,"both refreshed effects remain until their longest deadline");
                if(age>=121){check(!WeakPoints.stunned(player)&&player.getAttributeValue(Attributes.MOVEMENT_SPEED)>0,"last deadline restores player movement");finish(null);}
            }catch(Throwable failure){failure.printStackTrace();finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped early"));});
    }
    void check(boolean valid,String message){(valid?checks:failures).add(message);}
    void finish(Throwable failure){
        if(done)return;done=true;if(failure!=null)failures.add(failure.toString());
        if(player!=null)player.discard();if(removed!=null)removed.discard();
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures)));}catch(Exception error){throw new RuntimeException(error);}
    }
}
