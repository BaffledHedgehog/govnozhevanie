package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Short-lived actual server fixture for connected laser link rendering and world reset. */
public final class LaserLinkRenderFixture implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.laserWork"));
    private static final BlockPos FIRST=new BlockPos(2,181,8), SECOND=new BlockPos(1026,181,8);
    private final Map<BlockPos,BlockState> oldBlocks=new LinkedHashMap<>();
    private final Map<Long,Boolean> oldForced=new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel overworld;
    private ServerPlayer player;
    private int stage,age,timeout;
    private boolean authenticated,prepared,done;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler,sender,s)->{
            if(handler.player.getGameProfile().name().equals("GV2LaserTest"))player=handler.player;
        });
        ServerMessageEvents.CHAT_MESSAGE.register((message,sender,bound)->{
            if(sender.getScoreboardName().equals("GV2LaserTest")
                    &&message.signedContent().equals("gv2_laser_link_ready"))authenticated=true;
        });
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;overworld=s.overworld();});
        ServerTickEvents.END_SERVER_TICK.register(s->{
            if(done||server==null)return;
            try {
                if(++timeout>1800)throw new AssertionError("render fixture timeout at stage "+stage);
                if(!authenticated)return;
                if(Files.exists(WORK.resolve("laser-client-failed")))
                    throw new AssertionError("client render probe failed: "+Files.readString(WORK.resolve("laser-client-failed")));
                if(!prepared){setup();return;}
                age++;
                if(stage==1&&Files.exists(WORK.resolve("laser-first-captured"))){
                    if(age>=2){
                        player.teleportTo(overworld,258.5,181.5,8.5,Set.of(),-90,0,false);
                        stage=2;age=0;Files.writeString(WORK.resolve("laser-midpoint-ready"),"ok");
                    }
                }else if(stage==2&&Files.exists(WORK.resolve("laser-midpoint-captured"))){
                    if(age>=2){
                        ServerLevel nether=server.getLevel(Level.NETHER);
                        if(nether==null)throw new AssertionError("Nether dimension is unavailable");
                        player.teleportTo(nether,8.5,100,0.5,Set.of(),0,0,false);
                        stage=3;age=0;Files.writeString(WORK.resolve("laser-entered-nether"),"ok");
                    }
                }else if(stage==3&&age>=2&&Files.exists(WORK.resolve("laser-nether-seen"))){
                    player.teleportTo(overworld,8.5,180,0.5,Set.of(),0,0,false);
                    stage=4;age=0;Files.writeString(WORK.resolve("laser-returned-overworld"),"ok");
                }else if(stage==4&&Files.exists(WORK.resolve("laser-second-captured"))){
                    finish(null);
                }
            } catch(Throwable failure){finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done)finish(new AssertionError("server stopped before render capture completed"));});
    }

    private void setup() throws Exception {
        player=server.getPlayerList().getPlayerByName("GV2LaserTest");
        if(player==null)throw new AssertionError("authenticated real client is missing");
        long firstPeer=LaserExchangers.peer(overworld,FIRST.asLong());
        long secondPeer=LaserExchangers.peer(overworld,SECOND.asLong());
        if(firstPeer!=Long.MIN_VALUE||secondPeer!=Long.MIN_VALUE)
            throw new AssertionError("render fixture endpoint already belongs to a saved link");
        for(ChunkPos chunk:new ChunkPos[]{ChunkPos.containing(FIRST),ChunkPos.containing(SECOND)}){
            long key=chunk.pack();
            oldForced.put(key,overworld.getForceLoadedChunks().contains(key));
            overworld.setChunkForced(chunk.x(),chunk.z(),true);
            overworld.getChunk(chunk.x(),chunk.z());
        }
        oldBlocks.put(FIRST,overworld.getBlockState(FIRST));oldBlocks.put(SECOND,overworld.getBlockState(SECOND));
        if(!oldBlocks.get(FIRST).isAir()||!oldBlocks.get(SECOND).isAir())
            throw new AssertionError("laser render fixture endpoints are not air");
        overworld.setBlock(FIRST,Content.LASER_EXCHANGER.defaultBlockState(),3);
        overworld.setBlock(SECOND,Content.LASER_EXCHANGER.defaultBlockState(),3);
        LaserExchangers.connect(overworld,FIRST,SECOND);
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().mayfly=true;player.getAbilities().flying=true;player.onUpdateAbilities();
        player.setNoGravity(true);
        player.teleportTo(overworld,0.5,181.5,8.5,Set.of(),-90,0,false);
        prepared=true;stage=1;age=0;
        Files.writeString(WORK.resolve("laser-fixture-ready"),"ok");
    }

    private void finish(Throwable failure) {
        if(done)return;done=true;
        try {
            if(overworld!=null){
                if(LaserExchangers.peer(overworld,FIRST.asLong())==SECOND.asLong())
                    LaserExchangers.removed(overworld,FIRST);
                for(var entry:oldBlocks.entrySet())overworld.setBlock(entry.getKey(),entry.getValue(),3);
                for(var entry:oldForced.entrySet()){
                    ChunkPos chunk=ChunkPos.unpack(entry.getKey());
                    overworld.setChunkForced(chunk.x(),chunk.z(),entry.getValue());
                }
            }
            var report=new LinkedHashMap<String,Object>();
            report.put("status",failure==null?"PASS":"FAIL");
            report.put("error",failure==null?null:failure.toString());
            report.put("checks",failure==null?new String[]{"long link rendered beside the transmitting exchanger",
                    "near-source item displays occupy the viewer's loaded entity section",
                    "link remains rendered near the midpoint of the long segment",
                    "Nether to overworld reset recreated the link with new entity IDs"}:new String[0]);
            Files.writeString(WORK.resolve("server-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));
            Files.writeString(WORK.resolve("done.txt"),"done");
        } catch(Exception e){throw new RuntimeException(e);}
    }
}
