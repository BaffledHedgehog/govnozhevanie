package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native paid-sensor lifecycle, real-time repeat, and nearby-source packet checks. */
public final class DimlaserAudioProbe implements ModInitializer {
    private static final BlockPos A=new BlockPos(8,100,8),B=A.east(5);
    private final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();
    private final List<String> checks=new ArrayList<>();
    private final List<Long> loopTimes=new ArrayList<>();
    private final List<BlockPos> loopPositions=new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer actor;
    private ProbePackets packets;
    private boolean powerA,powerB,done,forced;
    private int phase,ticks,seen;
    private long settle,waitUntil,firstStart;

    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;try{setup();}catch(Throwable e){finish(e);}});
        ServerTickEvents.START_LEVEL_TICK.register(l->{
            if(done||l!=level)return;
            try {
                if(powerA)require(DimensionalVulnerabilitySensors.work(level,A),null);
                if(powerB)require(DimensionalVulnerabilitySensors.work(level,B),null);
            }catch(Throwable e){finish(e);}
        });
        ServerTickEvents.END_SERVER_TICK.register(s->{if(!done&&level!=null)try{advance();}catch(Throwable e){finish(e);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done)finish(new AssertionError("sensor audio probe stopped early"));});
    }
    private void setup() {
        level=server.getLevel(Level.NETHER);
        forced=!level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));
        if(forced)level.setChunkForced(0,0,true);
        level.getChunk(0,0);
        for(var pos:List.of(A,B)) {
            require(level.getBlockEntity(pos)==null,"fixture leaves existing block entities untouched");
            saved.put(pos,level.getBlockState(pos));
            level.setBlock(pos,Content.DIMENSIONAL_VULNERABILITY_SENSOR.defaultBlockState(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }
        actor=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2DimAudio"));
        packets=new ProbePackets(actor);actor.setNoGravity(true);
        actor.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        actor.setPos(Vec3.atCenterOf(A).add(0,0,1));
        server.getPlayerList().getPlayers().add(actor);level.addNewPlayer(actor);
        settle=level.getGameTime()+60;
    }
    private void advance() throws Exception {
        if(++ticks>2400)throw new AssertionError("sensor audio timeout at phase "+phase);
        for(int i=seen;i<packets.sent.size();i++)if(packets.sent.get(i) instanceof ClientboundSoundPacket sound
                &&sound.getSound().value().equals(Content.DIMLASER_LOOP)) {
            loopTimes.add(System.nanoTime());loopPositions.add(BlockPos.containing(sound.getX(),sound.getY(),sound.getZ()));
        }
        seen=packets.sent.size();
        int starts=count(Content.DIMLASER_START),loops=count(Content.DIMLASER_LOOP),stops=count(Content.DIMLASER_STOP);
        switch(phase) {
            case 0 -> {if(level.getGameTime()<settle)return;
                require(starts+loops+stops==0,"unpowered sensors remain silent");powerA=true;phase=1;}
            case 1 -> {
                require(starts==1&&loops==0,"powered sensor plays one intro before its loop");
                firstStart=System.nanoTime();phase=2;
            }
            case 2 -> {require(starts==1,"intro does not repeat while power is stable");if(loops==0)return;
                require(loops==1&&loopTimes.getFirst()-firstStart>=1_950_000_000L,"first loop waits for the intro overlap point");phase=3;}
            case 3 -> {if(loops<2)return;
                long gap=loopTimes.get(1)-loopTimes.get(0);
                require(starts==1&&loops==2&&gap>=8_800_000_000L&&gap<9_000_000_000L,
                        "repeat arrives inside the 150ms overlap before the 9s clip ends: "+gap/1_000_000+"ms");
                powerA=false;phase=4;}
            case 4 -> {
                require(stops==1&&stopped(Content.DIMLASER_LOOP)>0&&stopped(Content.DIMLASER_START)>0,
                        "power loss cancels intro and loop and plays shutdown once");waitUntil=level.getGameTime()+3;phase=5;}
            case 5 -> {if(level.getGameTime()<waitUntil)return;
                require(loops==2&&stops==1,"inactive sensor sends no delayed loop or repeated shutdown");powerA=true;phase=6;}
            case 6 -> {
                require(starts==2&&loops==2&&stopped(Content.DIMLASER_STOP)>=2,"restart begins a new intro and cancels the previous shutdown tail");
                powerA=false;phase=7;}
            case 7 -> {require(stops==2,"power loss during startup plays shutdown");waitUntil=System.nanoTime()+2_300_000_000L;phase=8;}
            case 8 -> {if(System.nanoTime()<waitUntil)return;
                require(loops==2&&starts==2&&stops==2,"aborted startup cannot start a late loop");powerA=true;powerB=true;phase=9;}
            case 9 -> {require(starts==3,"two nearby sensors use one closest startup voice per listener");phase=10;}
            case 10 -> {if(loops<3)return;actor.setPos(Vec3.atCenterOf(A).add(40,0,0));phase=11;}
            case 11 -> {require(stops==2,"walking away stops playback without a false machine shutdown");actor.setPos(Vec3.atCenterOf(B));phase=12;}
            case 12 -> {require(loops==4&&starts==3&&loopPositions.getLast().equals(B),"returning near a running sensor resumes its loop without replaying startup");powerB=false;phase=13;}
            case 13 -> {require(stops==3&&loops==5&&loopPositions.getLast().equals(A),"stopping the closest sensor hands audio to the other powered sensor immediately");powerA=false;phase=14;}
            case 14 -> {require(stops==4,"last active sensor shuts down cleanly");powerA=true;phase=15;}
            case 15 -> {require(starts==4&&loops==5,"block-removal fixture is in startup");
                level.setBlock(A,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);phase=16;}
            case 16 -> {require(stops==5&&loops==5,"removing the sensor cancels startup and leaves no running loop");powerA=false;finish(null);}
            default -> throw new AssertionError("unknown phase");
        }
    }
    private int count(SoundEvent event) {
        return (int)packets.sent.stream().filter(p->p instanceof ClientboundSoundPacket sound&&sound.getSound().value().equals(event)).count();
    }
    private int stopped(SoundEvent event) {
        return (int)packets.sent.stream().filter(p->p instanceof ClientboundStopSoundPacket stop&&event.location().equals(stop.getName())).count();
    }
    private void require(boolean valid,String message) {
        if(!valid)throw new AssertionError(message==null?"paid sensor failed to work":message);
        if(message!=null&&!checks.contains(message))checks.add(message);
    }
    private void finish(Throwable failure) {
        if(done)return;done=true;powerA=false;powerB=false;
        if(failure!=null)failure.printStackTrace();
        try {
            for(var entry:saved.entrySet())level.setBlock(entry.getKey(),entry.getValue(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
            if(actor!=null){server.getPlayerList().getPlayers().remove(actor);actor.discard();}
            if(forced)level.setChunkForced(0,0,false);
        }catch(Throwable cleanup){if(failure==null)failure=cleanup;}
        try {
            var report=new LinkedHashMap<String,Object>();report.put("status",failure==null?"PASS":"FAIL");report.put("checks",checks);
            report.put("loop_repeats",loopTimes.size());report.put("phase",phase);
            if(failure!=null)report.put("error",failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(report)+"\n");
        }catch(Exception e){throw new RuntimeException(e);}
    }
}
