package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.server.level.*;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import java.nio.file.*;
import java.util.*;

/** Native effect updates verify overlapping stuns and cleanup after entity removal. */
public final class WeakPointEdgeProbe implements ModInitializer {
    ServerLevel world;ServerPlayer player,removed;Mob stunnedMob;Warden warden;Enderman neutral;long start,last=Long.MIN_VALUE;boolean done;
    final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            world=server.overworld();start=world.getGameTime();
            player=ProbeActors.create(world,new GameProfile(UUID.randomUUID(),"GV2WeakEdge"));player.setPos(8.5,250,8.5);
            removed=ProbeActors.create(world,new GameProfile(UUID.randomUUID(),"GV2WeakGone"));removed.setPos(9.5,250,8.5);
            stunnedMob=EntityTypes.ZOMBIE.create(world,EntitySpawnReason.TRIGGERED);stunnedMob.setPos(10.5,250,8.5);world.addFreshEntity(stunnedMob);stunnedMob.setTarget(player);
            warden=EntityTypes.WARDEN.create(world,EntitySpawnReason.TRIGGERED);warden.setPos(12.5,250,8.5);world.addFreshEntity(warden);
            warden.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET,player);
            warden.getBrain().setMemory(MemoryModuleType.HURT_BY_ENTITY,player);
            warden.getBrain().setMemory(MemoryModuleType.ANGRY_AT,player.getUUID());
            warden.increaseAngerAt(player,150,false);
            neutral=EntityTypes.ENDERMAN.create(world,EntitySpawnReason.TRIGGERED);neutral.setPos(14.5,250,8.5);world.addFreshEntity(neutral);
            ((NeutralMob)neutral).setPersistentAngerTarget(net.minecraft.world.entity.EntityReference.of(player));
            ((NeutralMob)neutral).setTimeToRemainAngry(1000);neutral.setTarget(player);
            WeakPoints.stun(player,60);WeakPoints.stun(removed,60);
            WeakPoints.stun(stunnedMob,40);
            WeakPoints.stun(warden,40);WeakPoints.stun(neutral,40);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done||player==null||last==world.getGameTime())return;last=world.getGameTime();
            try{
                long age=world.getGameTime()-start;
                // Fake actors are not in the native player tick list. Tick the real
                // LivingEntity effect implementation once per advancing world tick.
                if(age>0)player.baseTick();
                if(age==1){
                    check(Content.WEAK_POINT_MARK.location().equals(Govnoshevanie2.id("weak_point_mark"))
                            &&Content.WEAK_POINT_CAST.location().equals(Govnoshevanie2.id("weak_point_cast"))
                            &&Content.WEAK_POINT_HIT.location().equals(Govnoshevanie2.id("weak_point_hit")),
                            "mark application, cast, and hit sound events are registered");
                    check(stunnedMob.getTarget()==null&&!stunnedMob.isNoAi()&&WeakPoints.stunned(stunnedMob),"stun clears mob aggro without changing persistent NoAI data");
                    check(warden.getTarget()==null&&!warden.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                            &&!warden.getBrain().hasMemoryValue(MemoryModuleType.HURT_BY)
                            &&!warden.getBrain().hasMemoryValue(MemoryModuleType.HURT_BY_ENTITY)
                            &&!warden.getBrain().hasMemoryValue(MemoryModuleType.ANGRY_AT)
                            &&warden.getClientAngerLevel()==0,"stun clears Warden attack, hurt, angry memories and all saved anger");
                    check(neutral.getTarget()==null&&((NeutralMob)neutral).getPersistentAngerTarget()==null
                            &&((NeutralMob)neutral).getPersistentAngerEndTime()==NeutralMob.NO_ANGER_END_TIME,
                            "stun clears Enderman persistent target and anger deadline");
                    stunnedMob.knockback(.4,1,0,world.damageSources().playerAttack(player),1);
                    check(!stunnedMob.isNoGravity()&&stunnedMob.getDeltaMovement().lengthSqr()>0,"mob stun preserves gravity and accepts knockback");
                }
                if(age==39)check(WeakPoints.stunned(stunnedMob)&&stunnedMob.getTarget()==null&&WeakPoints.stunned(warden)&&warden.getTarget()==null
                                &&!warden.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)&&warden.getClientAngerLevel()==0,
                        "mobs remain unable to attack or reacquire through tick 39");
                if(age==41)check(!WeakPoints.stunned(stunnedMob)&&!stunnedMob.isNoAi(),"mob AI restores after the full 40-tick stun");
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
        if(player!=null)player.discard();if(removed!=null)removed.discard();if(stunnedMob!=null)stunnedMob.discard();if(warden!=null)warden.discard();if(neutral!=null)neutral.discard();
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures)));}catch(Exception error){throw new RuntimeException(error);}
    }
}
