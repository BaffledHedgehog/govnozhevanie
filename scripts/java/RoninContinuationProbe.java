package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Native pursuit after a sword storm while the survival player keeps looking at it. */
public final class RoninContinuationProbe implements ModInitializer {
    private ServerLevel level;private ServerPlayer player;private Enderman ronin;
    private final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    private final Set<Long> forced=new HashSet<>();
    private final List<String> checks=new ArrayList<>();
    private int ticks,stormTicks,chaseStarted=-1,stage;private boolean done;
    private Vec3 chaseOrigin,lastPosition;private double maxStep;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done||level==null)return;try{tick();}catch(Throwable e){finish(e);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("early stop"));});
    }
    private void tick(){
        ticks++;
        if(ticks==1){
            for(int x=-1;x<=1;x++)for(int z=-1;z<=2;z++){
                long key=ChunkPos.pack(x,z);if(!level.getForceLoadedChunks().contains(key)){forced.add(key);level.setChunkForced(x,z,true);}level.getChunk(x,z);
            }
            for(int x=-8;x<=16;x++)for(int z=-12;z<=40;z++)set(new BlockPos(x,249,z),Blocks.SMOOTH_STONE.defaultBlockState());
            var profile=new GameProfile(UUID.randomUUID(),"GV2RoninRoute");ProbeActors.create(level,profile);
            player=new ServerPlayer(level.getServer(),level,profile,net.minecraft.server.level.ClientInformation.createDefault());
            new ProbePackets(player);
            player.setGameMode(GameType.SURVIVAL);player.setNoGravity(true);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);player.setHealth(1000);player.setPos(.5,250,8.5);
            level.addNewPlayer(player);
            ronin=net.minecraft.world.entity.EntityTypes.ENDERMAN.create(level,net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            var tag=new net.minecraft.nbt.CompoundTag();Ronin.prepareSummon(tag);
            ronin.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),tag));
            ronin.snapTo(.5,250,-5.5,0,0);ronin.setPersistenceRequired();ronin.setNoAi(true);
            Ronin.prepareTracking(ronin);level.addFreshEntity(ronin);return;
        }
        player.setPos(.5,250,stage>=2?32.5:8.5);player.setDeltaMovement(Vec3.ZERO);
        Vec3 gaze=ronin.getEyePosition().subtract(player.getEyePosition());
        player.setYRot((float)Math.toDegrees(Math.atan2(-gaze.x,gaze.z)));
        player.setXRot((float)-Math.toDegrees(Math.atan2(gaze.y,gaze.horizontalDistance())));
        var state=Ronin.state(ronin);
        if(ticks==60){
            ronin.setNoAi(false);state.acquire(player);state.enter(Ronin.Phase.STORM);stage=1;
            require(state.target==player&&ronin.getTarget()==player,"storm locks onto the survival player");
        }
        if(stage==1){
            if(state.phase==Ronin.Phase.STORM)stormTicks++;
            else{
                require(stormTicks>=RoninPatterns.ATTACK_TICKS,"full native sword storm completes before pursuit");
                require(state.phase==Ronin.Phase.CHASE,"storm continues into chase at fourteen blocks");
                chaseStarted=ticks;chaseOrigin=lastPosition=ronin.position();stage=2;
            }
        }else if(stage==2){
            maxStep=Math.max(maxStep,ronin.position().distanceTo(lastPosition));lastPosition=ronin.position();
            require(state.target==player&&ronin.getTarget()==player,"native pursuit retains the same player target");
            if(state.phase==Ronin.Phase.CHASE)require(ronin.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(Govnoshevanie2.id("ronin_chase")),"chase retains the forty-percent speed bonus");
            if(state.phase==Ronin.Phase.MELEE){
                require(ronin.position().distanceTo(chaseOrigin)>20,"native pursuit actually walks more than twenty blocks toward a staring player");
                require(maxStep<1.5,"native pursuit uses continuous movement, without teleport recovery");
                checks.add("post-storm native pursuit reaches melee within 180 ticks");stage=3;player.setHealth(1000);player.setInvulnerableTime(0);
            }else if(ticks-chaseStarted>180)throw new AssertionError("post-storm chase remains stuck: phase="+state.phase+" age="+state.age);
        }else if(stage==3){
            if(player.getHealth()<1000){
                checks.add("native melee damages the survival player after recovery");
                ronin.setTarget(null);player.setInvulnerableTime(0);stage=4;
            }else if(ticks-chaseStarted>240)throw new AssertionError("melee never attacks: phase="+state.phase+" pos="+ronin.position()+" distance="+ronin.distanceTo(player)+" immunity="+player.getInvulnerableTime());
        }else if(stage==4){
            require(state.target==player&&ronin.getTarget()==player,"vanilla target reset does not erase combat ownership");finish(null);
        }
        if(ticks>420)throw new AssertionError("continuation timeout: "+state.phase);
    }
    private void set(BlockPos p,BlockState value){blocks.putIfAbsent(p,level.getBlockState(p));level.setBlock(p,value,2);}
    private void require(boolean valid,String text){if(!valid)throw new AssertionError(text);if(!checks.contains(text))checks.add(text);}
    private void finish(Throwable failure){
        if(done)return;done=true;
        if(ronin!=null){if(Ronin.state(ronin)!=null)Ronin.state(ronin).close();ronin.discard();}
        if(player!=null)level.removePlayerImmediately(player,Entity.RemovalReason.DISCARDED);
        if(level!=null){blocks.forEach((p,s)->level.setBlock(p,s,2));for(long key:forced)level.setChunkForced(ChunkPos.getX(key),ChunkPos.getZ(key),false);}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",failure==null?"PASS":"FAIL", "error",failure==null?"":failure.toString(),"checks",checks)));}
        catch(Exception e){throw new RuntimeException(e);}
    }
}
