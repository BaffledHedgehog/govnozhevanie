package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import eu.pb4.polymer.soundpatcher.impl.SoundRemapperImpl;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native break/hit sound routing for every allocated full-cube carrier sound family. */
public final class CustomBlockSoundProbe implements ModInitializer {
    private record Sounds(net.minecraft.world.level.block.SoundType carrier,net.minecraft.world.level.block.SoundType actual) {}
    private final List<String> checks=new ArrayList<>();
    private boolean forced,done;private int age;
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server->{var level=server.overworld();forced=level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));level.setChunkForced(0,0,true);level.getChunk(0,0);});
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done || ++age<40)return;done=true;
            var level=server.overworld();var pos=new BlockPos(7,300,7);var original=level.getBlockState(pos);
            var actor=new ServerPlayer(server,level,new GameProfile(UUID.randomUUID(),"GV2BlockSounds"),ClientInformation.createDefault());
            var packets=new ProbePackets(actor);actor.setPos(7.5,300,7.5);level.players().add(actor);String error="";
            try {
                require(level.getBlockEntity(pos)==null,"fixture has no pre-existing block entity");
                Map<Sounds,BlockState> representatives=new LinkedHashMap<>();int states=0;
                for(Block block:BuiltInRegistries.BLOCK)if(block instanceof TexturedBlock textured)for(var state:block.getStateDefinition().getPossibleStates()) {
                    states++;var carrier=textured.getPolymerBlockState(state,null).getSoundType();
                    require(SoundRemapperImpl.SOUND_EXCEPTION_IGNORER.contains(carrier.getBreakSound().location()),"carrier break is aliased: "+BuiltInRegistries.BLOCK.getKey(block)+state.getValues());
                    require(SoundRemapperImpl.SOUND_EXCEPTION_IGNORER.contains(carrier.getHitSound().location()),"carrier hit is aliased: "+BuiltInRegistries.BLOCK.getKey(block)+state.getValues());
                    if(!(block instanceof EntityBlock))representatives.putIfAbsent(new Sounds(carrier,state.getSoundType()),state);
                }
                require(states>0,"enumerated allocated custom block states");
                require(representatives.keySet().stream().anyMatch(pair->pair.carrier==Blocks.TARGET.defaultBlockState().getSoundType()),"target fallback family is covered");
                for(var entry:representatives.entrySet()) {
                    var state=entry.getValue();level.setBlock(pos,state,2);packets.sent.clear();
                    level.levelEvent(null,2001,pos,Block.getId(state));
                    var sounds=packets.sent.stream().filter(ClientboundSoundPacket.class::isInstance).map(ClientboundSoundPacket.class::cast).toList();
                    require(sounds.size()==1 && sounds.getFirst().getSound().value().equals(state.getSoundType().getBreakSound()),"one actual server break sound for "+BuiltInRegistries.BLOCK.getKey(state.getBlock()));
                    packets.sent.clear();level.levelEvent(null,2020,pos,0);
                    sounds=packets.sent.stream().filter(ClientboundSoundPacket.class::isInstance).map(ClientboundSoundPacket.class::cast).toList();
                    require(sounds.size()==1 && sounds.getFirst().getSound().value().equals(state.getSoundType().getHitSound()),"one actual server hit sound for "+BuiltInRegistries.BLOCK.getKey(state.getBlock()));
                }
                for(var vanilla:List.of(Blocks.OAK_PLANKS,Blocks.GRASS_BLOCK)) {
                    var state=vanilla.defaultBlockState();packets.sent.clear();level.levelEvent(null,2001,pos,Block.getId(state));
                    var sounds=packets.sent.stream().filter(ClientboundSoundPacket.class::isInstance).map(ClientboundSoundPacket.class::cast).toList();
                    require(sounds.size()==1&&sounds.getFirst().getSound().value().equals(state.getSoundType().getBreakSound()),"native "+BuiltInRegistries.BLOCK.getKey(vanilla)+" retains one break sound");
                    require(!SoundRemapperImpl.remap(state.getSoundType().getBreakSound()).location().equals(state.getSoundType().getBreakSound().location()),"native sound has playable server alias");
                }
            } catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
            finally {
                level.setBlock(pos,original,2);level.players().remove(actor);actor.discard();if(!forced)level.setChunkForced(0,0,false);
                try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error))+"\n");}catch(Exception failure){throw new RuntimeException(failure);}
            }
        });
    }
    private void require(boolean value,String detail){if(!value)throw new AssertionError(detail);checks.add(detail);}
}
