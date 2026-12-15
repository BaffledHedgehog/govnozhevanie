package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Native empty-server autosave/pause, observed by main-thread tasks while world ticks stop. */
public final class OrbGeneratorIdleProbe implements ModInitializer {
    private static final AABB AREA = new AABB(-610,48,1398,-578,80,1440);
    private static final List<BlockPos> HOPPERS = List.of(new BlockPos(-600,63,1421),new BlockPos(-600,63,1422),
            new BlockPos(-592,64,1417),new BlockPos(-592,64,1423));
    private final String phase = System.getProperty("gv2.orbLifecyclePhase");
    private final int runTicks = Integer.getInteger("gv2.orbLifecycleTicks",12_000);
    private final boolean emptyRestart = "idle-restart".equals(phase);
    private final List<Map<String,Object>> cycles = new ArrayList<>();
    private final AtomicBoolean queued = new AtomicBoolean();
    private DedicatedServer server;
    private ServerLevel level;
    private ServerPlayer witness;
    private ScheduledExecutorService poller;
    private int previousPause,stage,polls,stable,held,completed;
    private boolean levelTicking,finished,strictAudits = true;
    private long started,previousTime,leftAt,pausedAt,resumeAt;
    private Audit frozen;
    private Map<String,Object> cycle;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(raw -> {
            server=(DedicatedServer)raw;level=server.overworld();previousPause=server.pauseWhenEmptySeconds();
            server.setPauseWhenEmptySeconds(emptyRestart?1:0);started=level.getGameTime();previousTime=started;
            if(emptyRestart){stage=2;leftAt=started;}
            else join();
            poller=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"gv2-orb-idle-probe");t.setDaemon(true);return t;});
            poller.scheduleAtFixedRate(()->{
                if(!queued.compareAndSet(false,true))return;
                server.execute(()->{try{if(!finished&&!levelTicking)step();}
                    catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}
                    finally{queued.set(false);}});
            },100,100,TimeUnit.MILLISECONDS);
        });
        ServerTickEvents.START_LEVEL_TICK.register(world->{if(world==level)levelTicking=true;});
        ServerTickEvents.END_LEVEL_TICK.register(world->{if(world==level)levelTicking=false;});
        ServerTickEvents.END_SERVER_TICK.register(raw->{
            if(finished||stage!=1||level==null)return;
            // Stop the accelerated warmup at an actual entity tick, near the
            // intake window on cycle 1 and on its open gate on cycle 2.
            boolean ready=completed==0?oldestOrbAge()>=4800:intakeOpen();
            if(ready){server.tickRateManager().stopSprinting();leave();}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(raw->{if(!finished)finish("server stopped before idle check completed");});
    }

    private void step() {
        if(++polls>1400)throw new AssertionError("idle fixture timeout at stage "+stage);
        long now=level.getGameTime();
        switch(stage){
            case 0 -> {
                if(!hoppersLoaded()||now-started<100)return;
                requireCounts(audit());
                server.setPauseWhenEmptySeconds(1);stage=1;
                server.tickRateManager().requestGameToSprint(runTicks);
            }
            case 1 -> {
                if(!server.tickRateManager().isSprinting())throw new AssertionError("intake/age pause point not reached during warmup");
            }
            case 2 -> {
                stable=now==previousTime?stable+1:0;previousTime=now;
                if(stable<3)return;
                pausedAt=now;frozen=audit();
                boolean comparable=frozen.hoppers().size()==4&&frozen.balls()==2&&frozen.suspensions()==0;
                if(!emptyRestart&&!comparable)throw new AssertionError("running fixture lost items before pause: "+frozen.summary());
                strictAudits &= comparable;
                cycle=new LinkedHashMap<>();cycle.put("grace_world_ticks",now-leftAt);
                cycle.put("frozen_audit_available",comparable);cycle.put("paused",frozen.summary());
                held=0;stage=3;
            }
            case 3 -> {
                Audit current=audit();
                if(!current.clocks().equals(frozen.clocks()))throw new AssertionError("dimension clocks advanced while empty and paused");
                if(Boolean.TRUE.equals(cycle.get("frozen_audit_available"))&&!current.equals(frozen))
                    throw new AssertionError("orb or hopper state changed during pause: before="+frozen.summary()+", after="+current.summary());
                if(++held<50)return;
                cycle.put("frozen_wall_samples",held);join();stage=4;
            }
            case 4 -> {
                if(now<=pausedAt)return;
                requireCounts(audit());resumeAt=now;stage=5;
                server.tickRateManager().requestGameToSprint(runTicks);
            }
            case 5 -> {
                if(now-resumeAt<runTicks)return;
                server.tickRateManager().stopSprinting();Audit after=audit();requireCounts(after);
                cycle.put("resume_world_ticks",now-resumeAt);cycle.put("after_resume",after.summary());cycles.add(cycle);
                if(++completed<(emptyRestart?1:2)){
                    stage=1;server.tickRateManager().requestGameToSprint(runTicks);
                }else finish("");
            }
            default -> throw new AssertionError("invalid idle stage");
        }
    }

    private void join() {
        if(witness==null){
            witness=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2OrbIdle"));
            witness.setPos(-2000.5,200,-2000.5);
        }
        if(!server.getPlayerList().getPlayers().contains(witness))server.getPlayerList().getPlayers().add(witness);
    }
    private void leave() {
        Audit before=audit();requireCounts(before);
        server.getPlayerList().getPlayers().remove(witness);
        if(server.getPlayerList().getPlayerCount()!=0)throw new AssertionError("fixture is not empty");
        leftAt=level.getGameTime();previousTime=leftAt;stable=0;stage=2;
    }
    private int oldestOrbAge(){
        int age=0;
        for(var item:level.getEntitiesOfClass(ItemEntity.class,AREA,e->e.getItem().is(Content.OBSCENE_BALL)))age=Math.max(age,item.getAge());
        return age;
    }
    private boolean intakeOpen(){
        var pos=HOPPERS.get(2);var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null&&chunk.getBlockState(pos).getValue(HopperBlock.ENABLED);
    }
    private boolean hoppersLoaded(){
        for(var pos:HOPPERS){var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if(chunk==null||!(chunk.getBlockEntities().get(pos) instanceof HopperBlockEntity))return false;}
        return true;
    }
    private record Orb(int age,String position,String motion,int count,boolean ball){}
    private record Audit(List<Long> clocks,Map<UUID,Orb> entities,Map<String,CompoundTag> hoppers,int balls,int suspensions){
        Map<String,Object> summary(){return Map.of("clocks",clocks,"entities",entities,"loaded_hoppers",hoppers.size(),"balls",balls,"suspensions",suspensions);}
    }
    private Audit audit(){
        var clocks=new ArrayList<Long>();
        for(var key:List.of(Level.OVERWORLD,Level.NETHER,Level.END))clocks.add(server.getLevel(key).getGameTime());
        var entities=new LinkedHashMap<UUID,Orb>();var hoppers=new LinkedHashMap<String,CompoundTag>();int balls=0,suspensions=0;
        for(var item:level.getEntitiesOfClass(ItemEntity.class,AREA,e->e.getItem().is(Content.OBSCENE_BALL)||e.getItem().is(Content.DRILLING_SUSPENSION))){
            boolean ball=item.getItem().is(Content.OBSCENE_BALL);int count=item.getItem().getCount();
            entities.put(item.getUUID(),new Orb(item.getAge(),item.position().toString(),item.getDeltaMovement().toString(),count,ball));
            if(ball)balls+=count;else suspensions+=count;
        }
        for(int z=87;z<=89;z++)for(int x=-38;x<=-36;x++){
            var chunk=level.getChunkSource().getChunkNow(x,z);if(chunk==null)continue;
            for(var be:chunk.getBlockEntities().values())if(be instanceof Container container){
                for(int slot=0;slot<container.getContainerSize();slot++){
                    var stack=container.getItem(slot);if(stack.is(Content.OBSCENE_BALL))balls+=stack.getCount();
                    if(stack.is(Content.DRILLING_SUSPENSION))suspensions+=stack.getCount();
                }
                if(HOPPERS.contains(be.getBlockPos()))hoppers.put(be.getBlockPos().toShortString(),be.saveCustomOnly(level.registryAccess()));
            }
        }
        return new Audit(clocks,entities,hoppers,balls,suspensions);
    }
    private void requireCounts(Audit audit){
        if(audit.balls()!=2||audit.suspensions()!=0)throw new AssertionError("orb conversion/loss: "+audit.summary());
    }
    private void finish(String error){
        if(finished)return;finished=true;
        if(poller!=null)poller.shutdownNow();
        if(server!=null){
            server.tickRateManager().stopSprinting();
            if(witness!=null)server.getPlayerList().getPlayers().remove(witness);
            server.setPauseWhenEmptySeconds(previousPause);
        }
        var result=new LinkedHashMap<String,Object>();result.put("phase",phase);result.put("error",error);
        result.put("status",error.isEmpty()?(strictAudits?"PASS":"INCOMPLETE") : "FAIL");
        result.put("pause_when_empty_seconds",1);result.put("presence_control","simulated far-away player count; native DedicatedServer pause");
        result.put("cycles",cycles);result.put("strict_frozen_audits",strictAudits);
        if(level!=null)result.put("final_audit",audit().summary());
        try{Files.writeString(Path.of(System.getProperty("gv2.orbLifecycleReport")),new GsonBuilder().setPrettyPrinting().create().toJson(result));}
        catch(Exception problem){throw new RuntimeException(problem);}
        if(server!=null)server.halt(false);
    }
}
