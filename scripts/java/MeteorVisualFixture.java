package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Uses the production detached meteor display beyond the ordinary entity tracker. */
public final class MeteorVisualFixture implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.meteorClientWork"));
    private MinecraftServer server;
    private ServerLevel level,oldLevel;
    private ServerPlayer player;
    private Vec3 oldPosition;
    private GameType oldMode;
    private float oldYaw,oldPitch;
    private boolean oldGravity,oldInvulnerable,forced,installed,cleaned,strafed;
    private LargeFireball meteor;
    private int age,stage;
    private long oldTime;
    private record AudioCase(String name,net.minecraft.world.level.block.state.BlockState state,int event) {}
    private final List<AudioCase> audioCases=new ArrayList<>();
    private int audioCase=-1;
    private boolean audioEmitted;
    private net.minecraft.core.BlockPos audioPos;
    private net.minecraft.world.level.block.state.BlockState audioOriginal;
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;level=s.overworld();oldTime=level.getDefaultClockTime();});
        ServerTickEvents.END_SERVER_TICK.register(s->{if(s==server)tick();});
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(s==server)cleanup(false,"server stopping");});
    }
    private void tick() {
        if(cleaned)return;
        try {
            if(++age>3000)throw new IllegalStateException("meteor visual test timed out");
            if(Files.exists(WORK.resolve("finish"))){cleanup(true,null);return;}
            if(player==null) {
                player=server.getPlayerList().getPlayerByName("GV2Meteor");if(player==null)return;
                oldLevel=player.level();oldPosition=player.position();oldMode=player.gameMode.getGameModeForPlayer();
                oldYaw=player.getYRot();oldPitch=player.getXRot();oldGravity=player.isNoGravity();oldInvulnerable=player.isPermanentlyInvulnerable();
                forced=level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));
                level.setChunkForced(0,0,true);level.getChunk(0,0);installed=true;
                level.clockManager().setTotalTicks(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK).getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD),6000);
                player.setGameMode(GameType.SPECTATOR);player.setNoGravity(true);player.setPermanentlyInvulnerable(true);
                meteor=new LargeFireball(EntityTypes.FIREBALL,level);MeteorExplosions.mark(meteor);meteor.setPos(.5,5000,.5);level.addFreshEntity(meteor);MeteorExplosions.addDisplay(level,meteor);
                player.teleportTo(level,.5,5000-player.getEyeHeight(),128.5,Set.of(),179.5f,0,false);
                publish("near");
            }
            // Hold this production display still so framebuffer comparisons are deterministic.
            if(stage!=2){meteor.setPos(.5,5000,.5);meteor.setDeltaMovement(Vec3.ZERO);}
            var display=MeteorPresentation.get(meteor);if(display==null)throw new AssertionError("production presentation absent");display.tick();
            if(Files.exists(WORK.resolve("command.txt"))) {
                String command=Files.readString(WORK.resolve("command.txt")).trim();
                if(command.equals("strafe")&&stage==0&&!strafed) {
                    strafed=true;
                    player.teleportTo(level,64.5,5000-player.getEyeHeight(),128.5,Set.of(),153.43495f,0,false);
                    publish("strafe");
                } else if(command.equals("far")&&stage==0) {
                    stage=1;float pitch=(float)-Math.toDegrees(Math.atan2(5000-(78+player.getEyeHeight()),400));
                    player.teleportTo(level,.5,78,400.5,Set.of(),179.5f,pitch,false);publish("far");
                } else if(command.equals("fall")&&stage==1) {
                    stage=2;publish("fall");
                } else if(command.equals("sounds")&&stage==2) {
                    stage=3;prepareAudio();audioCase=0;publishAudio();
                } else if(stage==3 && command.equals("sound-ready:"+audioCase) && !audioEmitted) {
                    var test=audioCases.get(audioCase);level.setBlock(audioPos,test.state(),2);
                    level.levelEvent(null,test.event(),audioPos,net.minecraft.world.level.block.Block.getId(test.state()));audioEmitted=true;
                } else if(stage==3 && command.equals("sound-next:"+audioCase) && audioEmitted) {
                    audioCase++;audioEmitted=false;
                    if(audioCase==audioCases.size()){stage=4;publish("sounds_done");}else publishAudio();
                } else if(command.equals("complete"))cleanup(true,null);
            }
        }catch(Throwable failure){failure.printStackTrace();cleanup(false,failure.toString());}
    }
    private void publish(String phase)throws Exception {
        Path temp=WORK.resolve("phase.json.tmp");Files.writeString(temp,new Gson().toJson(Map.of("phase",phase)));
        Files.move(temp,WORK.resolve("phase.json"),StandardCopyOption.REPLACE_EXISTING);
    }
    private void prepareAudio() {
        audioPos=player.blockPosition().above(5);audioOriginal=level.getBlockState(audioPos);
        if(level.getBlockEntity(audioPos)!=null)throw new AssertionError("occupied audio fixture");
        var choices=new LinkedHashMap<String,net.minecraft.world.level.block.state.BlockState>();
        for(var block:net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            if(!(block instanceof TexturedBlock textured)||block instanceof net.minecraft.world.level.block.EntityBlock)continue;
            for(var state:block.getStateDefinition().getPossibleStates()) {
                var carrier=textured.getPolymerBlockState(state,null);
                if(carrier.is(net.minecraft.world.level.block.Blocks.TARGET)&&carrier.getSoundType()!=state.getSoundType())choices.putIfAbsent("target_custom",state);
                if(state.getSoundType()==net.minecraft.world.level.block.SoundType.STONE)choices.putIfAbsent("stone_custom",state);
                if(state.getSoundType()==net.minecraft.world.level.block.SoundType.METAL)choices.putIfAbsent("metal_custom",state);
            }
        }
        if(!choices.containsKey("target_custom"))throw new AssertionError("target sound fallback not represented");
        choices.put("vanilla_grass",net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
        for(var entry:choices.entrySet())for(int event:new int[]{2001,2020})audioCases.add(new AudioCase(entry.getKey()+"_"+(event==2001?"break":"hit"),entry.getValue(),event));
    }
    private void publishAudio()throws Exception {
        var test=audioCases.get(audioCase);var sound=test.event()==2001?test.state().getSoundType().getBreakSound():test.state().getSoundType().getHitSound();
        var expected=eu.pb4.polymer.soundpatcher.impl.SoundRemapperImpl.remap(sound).location().toString();
        var data=new LinkedHashMap<String,Object>();data.put("phase","sounds");data.put("case",audioCase);data.put("name",test.name());data.put("expected",expected);data.put("original",sound.location().toString());
        data.put("position",List.of(audioPos.getX()+.5,audioPos.getY()+.5,audioPos.getZ()+.5));
        Path temp=WORK.resolve("phase.json.tmp");Files.writeString(temp,new Gson().toJson(data));Files.move(temp,WORK.resolve("phase.json"),StandardCopyOption.REPLACE_EXISTING);
    }
    private void cleanup(boolean passed,String error) {
        if(cleaned||server==null)return;cleaned=true;
        try {
            if(meteor!=null)meteor.discard();
            if(audioOriginal!=null)level.setBlock(audioPos,audioOriginal,2);
            if(installed){level.setChunkForced(0,0,forced);level.clockManager().setTotalTicks(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK).getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD),oldTime);}
            if(player!=null&&oldPosition!=null){player.setGameMode(oldMode);player.setNoGravity(oldGravity);player.setPermanentlyInvulnerable(oldInvulnerable);player.teleportTo(oldLevel,oldPosition.x,oldPosition.y,oldPosition.z,Set.of(),oldYaw,oldPitch,false);}
            var result=new LinkedHashMap<String,Object>();result.put("passed",passed);result.put("player_and_forceload_restored",true);result.put("production_display_destroyed",meteor==null||MeteorPresentation.get(meteor)==null);if(error!=null)result.put("error",error);
            Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(result));
        }catch(Throwable failure){try{Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(Map.of("passed",false,"error",failure.toString())));}catch(Exception ignored){}}
    }
}
