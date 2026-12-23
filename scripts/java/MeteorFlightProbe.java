package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Real world scheduler, including a loaded chunk outside entity simulation. */
public final class MeteorFlightProbe implements ModInitializer {
    final List<String> checks=new ArrayList<>();
    final Map<BlockPos,net.minecraft.world.level.block.state.BlockState> original=new LinkedHashMap<>();
    final List<ServerPlayer> actors=new ArrayList<>();
    ServerLevel level;LargeFireball meteor;MeteorChunks.Lease lease;int age,flightTicks;boolean started,done,reloaded;
    double expectedY=5000,velocity;
    void require(boolean value,String reason){if(!value)throw new AssertionError(reason);checks.add(reason);}
    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();lease=MeteorChunks.acquire(level,new net.minecraft.world.level.ChunkPos(24,0),0);server.tickRateManager().requestGameToSprint(4000);});
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done)return;
            try{
                if(++age>3800)throw new AssertionError("actual flight timed out");
                if(!started){if(age<40||!lease.ready.isDone())return;setup();started=true;return;}
                flightTicks++;velocity-=.04;expectedY+=velocity;velocity*=.98;
                if(!meteor.isRemoved()){
                    if(Math.abs(meteor.getY()-expectedY)>.00001||Math.abs(meteor.getDeltaMovement().y-velocity)>.00001)
                        throw new AssertionError("scheduler flight mismatch at tick "+flightTicks+": "+meteor.getY()+" expected "+expectedY);
                    if(flightTicks==400){
                        require(meteor.getY()>4200&&meteor.getY()<4400,"twenty seconds of real server ticks retain long warning height");
                        require(MeteorPresentation.get(meteor).view(actors.getFirst()).holder.getPos().distanceTo(meteor.position())<.00001,"wire display follows actual projectile world position during descent");
                        var viewer=actors.getFirst();viewer.setPos(viewer.position().add(64,0,24));viewer.setYRot(viewer.getYRot()+73);viewer.setXRot(-35);
                        var presentation=MeteorPresentation.get(meteor);presentation.tick();
                        require(presentation.view(viewer).holder.getPos().distanceTo(meteor.position())<.00001,
                                "moving and rotating viewer cannot change the meteor's world anchor");
                        require(presentation.view(viewer).display.getScale().equals(new org.joml.Vector3f(30))
                                &&presentation.view(viewer).display.getTranslation().equals(new org.joml.Vector3f(-15)),
                                "moving viewer cannot rescale or recenter the real thirty-block meteor");
                    }
                    if(flightTicks==700)require(meteor.getY()>3500,"projectile survives falling-block native 600-tick lifetime");
                    if(flightTicks==1000){
                        var tag=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());meteor.saveWithoutId(tag);meteor.discard();
                        meteor=new LargeFireball(EntityTypes.FIREBALL,level);meteor.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),tag.buildResult()));
                        require(MeteorExplosions.marked(meteor)&&level.addFreshEntity(meteor),"native save/load preserves marker, position and falling velocity");reloaded=true;
                    }
                    if(flightTicks%100==0)for(var actor:actors)((ProbePackets)actor.connection).sent.clear();
                    return;
                }
                require(reloaded&&flightTicks>2500&&flightTicks<2700,"Y5000 meteor reaches actual terrain after over two minutes of falling");
                require(MeteorPresentation.get(meteor)==null,"impact destroys all world-anchored displays");
                require(lease.keys.size()==1,"flight owns only the chosen chunk, not a loaded 400-block disk");
                finish(null);
            }catch(Throwable failure){finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("early stop"));});
    }
    void setup(){
        for(int distance:new int[]{0,999,1000,1001,50000}){
            var actor=new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),"Meteor"+distance),ClientInformation.createDefault());
            actor.setPos(384+distance,64,0);new ProbePackets(actor);level.players().add(actor);actors.add(actor);
        }
        WorldDecay.meteorThunder(level,new Vec3(384,5000,0));
        for(int i=0;i<actors.size();i++){
            var sounds=((ProbePackets)actors.get(i).connection).sent.stream().filter(p->p instanceof ClientboundSoundPacket).map(p->(ClientboundSoundPacket)p).toList();
            require(sounds.size()==(i<=2?1:0),"thunder horizontal recipient "+i);
            if(i<=2)require(actors.get(i).getEyePosition().distanceTo(new Vec3(sounds.getFirst().getX(),sounds.getFirst().getY(),sounds.getFirst().getZ()))<8.3,"thunder remains audible despite Y5000");
        }
        for(int y=63;y<level.getMaxY();y++){
            var p=new BlockPos(384,y,0);original.put(p,level.getBlockState(p));level.setBlock(p,(y==63?Blocks.STONE:Blocks.AIR).defaultBlockState(),2|16);
        }
        meteor=new LargeFireball(EntityTypes.FIREBALL,level);MeteorExplosions.mark(meteor);meteor.setPos(384.5,5000,.5);meteor.setDeltaMovement(Vec3.ZERO);
        require(level.addFreshEntity(meteor),"native meteor added above world build height");
        var presentation=MeteorPresentation.get(meteor);
        require(presentation!=null&&presentation.viewerCount()==actors.size(),"all viewers receive display beyond native tracker distance");
        for(var actor:actors){
            var view=presentation.view(actor);require(view.display.getViewRange()==Float.MAX_VALUE&&view.display.getScale().x()==30,"real 30-block display with maximum visibility");
            require(view.display.getTranslation().equals(new org.joml.Vector3f(-15)),"display is centered on actual world position, never camera-projected");
        }
        require(((ProbePackets)actors.getFirst().connection).sent.stream().anyMatch(p->p instanceof ClientboundLevelChunkWithLightPacket),"chosen meteor chunk is sent to nearby client");
        require(!level.isPositionEntityTicking(meteor.blockPosition()),"fixture deliberately lies outside native entity-ticking chunks");
        var context=new WorldDecay.Context(true,1,0,0,-64,320,63);var random=net.minecraft.util.RandomSource.create(123);
        int outer=0;
        for(int i=0;i<4096;i++){
            var position=WorldDecay.meteorPosition(level,context,new Vec3(300000,64,0),random);
            double radius=position.subtract(new Vec3(300000,5000,0)).length();
            if(position.y!=5000||radius>400.0001)throw new AssertionError("invalid scatter");if(radius>320)outer++;
        }
        require(outer>1200,"uniform 400-block scatter includes points beyond common view distance");
        require(Math.abs(WorldDecayRules.meteorProbability(300000)-.0000027)<1e-12,"meteor event probability reduced exactly 100-fold");
    }
    void finish(Throwable failure){
        if(done)return;done=true;if(failure!=null)failure.printStackTrace();
        if(meteor!=null)meteor.discard();original.forEach((p,state)->level.setBlock(p,state,2|16));
        for(var actor:actors){level.players().remove(actor);actor.discard();}if(lease!=null)lease.close();
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString(),"actual_server_flight_ticks",flightTicks)));}
        catch(Exception error){throw new RuntimeException(error);}
    }
}
