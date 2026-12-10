package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Native landing hooks and real gravity for Ronin's bounded fall recovery. */
public final class RoninFallProbe implements ModInitializer {
    private static final BlockPos FLOOR=new BlockPos(168,200,168);
    private final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    private final List<Entity> owned=new ArrayList<>();
    private final List<String> checks=new ArrayList<>();
    private ServerLevel level;private ServerPlayer actor;private Enderman ronin;private boolean forced,done;private int ticks,fallStart;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();forced=level.getForceLoadedChunks().contains(ChunkPos.pack(10,10));
            if(!forced)level.setChunkForced(10,10,true);level.getChunk(10,10);});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done||level==null)return;try{
            if(++ticks==20)setup();
            else if(fallStart>0){
                require(ronin.getHealth()==ronin.getMaxHealth(),"native falling Ronin loses no health");
                if(ronin.position().y<210&&ronin.fallDistance==0){
                    require(ronin.getY()>=201&&SafeTeleport.isSafeLanding(level,ronin,ronin.position()),"real gravity returns Ronin to the surface after ten blocks");
                    require(ticks-fallStart<40,"fall recovery happens before a long fall can reach the void");finish(null);
                }else if(ticks-fallStart>60)throw new AssertionError("native gravity never recovered "+ronin.position()+" fall="+ronin.fallDistance);
            }
        }catch(Throwable failure){failure.printStackTrace();finish(failure);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("early stop"));});
    }
    private void setup(){
        var profile=new GameProfile(UUID.randomUUID(),"GV2RoninFall");ProbeActors.create(level,profile).discard();
        actor=new ServerPlayer(level.getServer(),level,profile,ClientInformation.createDefault());new ProbePackets(actor);
        actor.setGameMode(GameType.SPECTATOR);actor.setPos(168.5,205,168.5);
        level.getServer().getPlayerList().getPlayers().add(actor);level.addNewPlayer(actor);
        for(int x=166;x<=170;x++)for(int z=166;z<=170;z++){
            set(new BlockPos(x,200,z),Blocks.STONE.defaultBlockState());
            for(int y=201;y<=230;y++)set(new BlockPos(x,y,z),Blocks.AIR.defaultBlockState());
        }
        // A genuine empty vertical column simulates missing End-island ground, without another world.
        for(int y=level.getMinY();y<level.getMaxY();y++)set(new BlockPos(174,y,168),Blocks.AIR.defaultBlockState());
        ronin=mob(true);var state=Ronin.state(ronin);ronin.setNoAi(true);
        ronin.setPos(168.5,212,168.5);ronin.setOnGround(false);ronin.fallDistance=10;state.tick();
        require(ronin.getY()==212,"exactly ten blocks does not trigger an early teleport");
        ronin.fallDistance=10.01;ronin.setDeltaMovement(0,-2,0);state.tick();
        require(Math.abs(ronin.getY()-201)<.01,"more than ten blocks returns to the heightmap surface");
        require(ronin.fallDistance==0&&ronin.getDeltaMovement().equals(Vec3.ZERO),"recovery clears accumulated fall and downward momentum");
        ronin.setPos(174.5,180,168.5);ronin.setOnGround(false);ronin.fallDistance=12;state.tick();
        require(ronin.getY()>200&&SafeTeleport.isSafeLanding(level,ronin,ronin.position()),"an empty column returns to the cached safe ground");
        ronin.setPos(174.5,170,168.5);ronin.fallDistance=0;
        require(!ronin.causeFallDamage(25,1,level.damageSources().fall())&&ronin.getHealth()==ronin.getMaxHealth()
                &&ronin.getY()>200,"native impact hook catches a landing before the next AI tick");
        ronin.setPos(174.5,level.getMinY()-80,168.5);ronin.fallDistance=50;
        ronin.hurtServer(level,level.damageSources().fellOutOfWorld(),4);
        require(ronin.getHealth()==ronin.getMaxHealth()&&SafeTeleport.isSafeLanding(level,ronin,ronin.position()),
                "void damage recovers a loaded Ronin to safe ground without health loss; hp="+ronin.getHealth()+" pos="+ronin.position()+" fall="+ronin.fallDistance);
        var victim=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);owned.add(victim);victim.setPos(169.5,201,168.5);victim.setNoAi(true);victim.setNoGravity(true);level.addFreshEntity(victim);
        state.acquire(victim);state.beginDash(false);state.enter(Ronin.Phase.DASH);
        ronin.setPos(174.5,180,168.5);ronin.setOnGround(false);ronin.fallDistance=11;state.tick();
        require(state.phase!=Ronin.Phase.DASH&&state.phase!=Ronin.Phase.DASH_CHARGE,"fall recovery cancels the old dash trajectory");
        require(state.target==victim&&ronin.getTarget()==victim,"recovery preserves the combat target");
        var vanilla=mob(false);float health=vanilla.getHealth();vanilla.causeFallDamage(12,1,level.damageSources().fall());
        require(vanilla.getHealth()<health,"ordinary Endermen retain native fall damage");
        ronin.setNoAi(false);ronin.setPos(168.5,224,168.5);ronin.setOnGround(false);ronin.fallDistance=0;ronin.setDeltaMovement(0,-.8,0);fallStart=ticks;
    }
    private Enderman mob(boolean custom){
        var mob=EntityTypes.ENDERMAN.create(level,EntitySpawnReason.COMMAND);owned.add(mob);
        if(custom){var tag=new CompoundTag();Ronin.prepareSummon(tag);mob.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),tag));}
        mob.setPos(168.5,201,168.5);mob.setNoAi(true);mob.setPersistenceRequired();if(custom)Ronin.prepareTracking(mob);level.addFreshEntity(mob);return mob;
    }
    private void set(BlockPos pos,BlockState state){blocks.putIfAbsent(pos,level.getBlockState(pos));level.setBlock(pos,state,2);}
    private void require(boolean valid,String text){if(!valid)throw new AssertionError(text);if(!checks.contains(text))checks.add(text);}
    private void finish(Throwable failure){if(done)return;done=true;try{
        for(var entity:owned){if(entity instanceof Enderman enderman&&Ronin.state(enderman)!=null)Ronin.state(enderman).close();entity.discard();}
        if(actor!=null){level.getServer().getPlayerList().getPlayers().remove(actor);actor.discard();}
        if(level!=null){for(var entry:blocks.entrySet())level.setBlock(entry.getKey(),entry.getValue(),2);if(!forced)level.setChunkForced(10,10,false);}
        Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                "status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString())));
    }catch(Exception error){throw new RuntimeException(error);}}
}
