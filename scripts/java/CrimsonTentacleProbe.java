package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.util.ProblemReporter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import java.nio.file.*;
import java.util.*;

/** Native pattern dispatch/equipment checks in the disposable flat fixture. */
public final class CrimsonTentacleProbe implements ModInitializer {
    private int ticks;private boolean done;private final List<String> checks=new ArrayList<>();
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(done||++ticks<45)return;done=true;var level=server.overworld();
        var forced=new ArrayList<net.minecraft.world.level.ChunkPos>();
        var actors=new ArrayList<net.minecraft.world.entity.Entity>();
        String status="PASS",error=null;
        try{
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++){
                var c=new net.minecraft.world.level.ChunkPos(x,z);forced.add(c);level.setChunkForced(x,z,true);
                level.getChunk(x,z);
            }
            var owner=EntityTypes.WITHER_SKELETON.create(level,EntitySpawnReason.COMMAND);actors.add(owner);owner.setPos(.5,80,.5);
            var player=ProbeActors.create(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"TentacleTarget"));actors.add(player);
            player.setGameMode(GameType.SURVIVAL);player.setPos(8.5,80,8.5);owner.setTarget(player);
            int[] expected={11,40,56,1,20,60,32},lengths={35,80,80,35,90,125,90};
            for(int pattern=0;pattern<7;pattern++){
                try(var state=new CrimsonWitherSkeleton.State(owner)){
                    state.nextPattern=pattern;
                    var baseline=Collections.newSetFromMap(new IdentityHashMap<CrimsonCircle,Boolean>());
                    for(var effect:WorldAttacks.active(level))
                        if(effect instanceof CrimsonCircle circle&&circle.owner()==owner)baseline.add(circle);
                    var seen=Collections.newSetFromMap(new IdentityHashMap<CrimsonCircle,Boolean>());
                    var times=new ArrayList<Integer>();
                    for(int tick=0;tick<lengths[pattern];tick++){
                        if(tick>0)state.activeTicks=1;
                        if(pattern==1&&tick%15==0)player.setPos(8.5+(tick/15),80,8.5-(tick/15));
                        state.tick();int before=seen.size();
                        for(var effect:WorldAttacks.active(level))
                            if(effect instanceof CrimsonCircle circle&&circle.owner()==owner&&!baseline.contains(circle))seen.add(circle);
                        if(seen.size()>before)times.add(tick);
                    }
                    require(seen.size()==expected[pattern],"native pattern "+(pattern+1)+" emits "+expected[pattern]+" circles");
                    if(pattern==1){
                        var wanted=new ArrayList<Integer>();for(int arc=0;arc<5;arc++)for(int i=0;i<8;i++)wanted.add(arc*15+i*2);
                        require(times.equals(wanted),"five tentacles launch every 15 ticks with eight circles every two ticks");
                    }
                }
            }
            var tag=new CompoundTag();CrimsonWitherSkeleton.prepareSummon(tag);
            var boss=EntityTypes.WITHER_SKELETON.create(level,EntitySpawnReason.COMMAND);actors.add(boss);
            boss.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),tag));
            double speed=boss.getAttributeValue(Attributes.MOVEMENT_SPEED);
            CrimsonWitherSkeleton.prepareTracking(boss);
            require(boss.getMainHandItem().is(Items.NETHERITE_SWORD),"crimson boss holds a netherite sword");
            require(boss.getMaxHealth()==60&&boss.getAttributeValue(Attributes.ARMOR)==20,"crimson boss has 60 health and 20 armor");
            require(Math.abs(boss.getAttributeValue(Attributes.MOVEMENT_SPEED)-speed*.7)<1e-7,"crimson movement is 70 percent of normal");
            boss.setHealth(47);
            var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());boss.saveWithoutId(output);
            var reload=EntityTypes.WITHER_SKELETON.create(level,EntitySpawnReason.COMMAND);actors.add(reload);
            reload.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));CrimsonWitherSkeleton.prepareTracking(reload);
            require(reload.getHealth()==47&&Math.abs(reload.getAttributeValue(Attributes.MOVEMENT_SPEED)-speed*.7)<1e-7
                    &&reload.getAttributeValue(Attributes.ARMOR)==20&&reload.getMainHandItem().is(Items.NETHERITE_SWORD),"reload preserves health, sword, armor and a single speed reduction");
        }catch(Throwable failure){status="FAIL";error=failure.toString();failure.printStackTrace();}
        finally{for(var actor:actors)actor.discard();for(var c:forced)level.setChunkForced(c.x(),c.z(),false);}
        try{var out=new LinkedHashMap<String,Object>();out.put("status",status);out.put("checks",checks);if(error!=null)out.put("error",error);
            Files.writeString(Path.of(System.getProperty("gv2.beamWork"),"crimson-tentacles.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(out));
        }catch(Exception ex){throw new RuntimeException(ex);}
    });}
    private void require(boolean ok,String message){if(!ok)throw new AssertionError(message);checks.add(message);}
}
