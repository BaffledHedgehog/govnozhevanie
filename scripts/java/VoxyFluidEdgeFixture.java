package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Small reversible Nether fluid-side models; no fluid ticks escape the fixture. */
public final class VoxyFluidEdgeFixture implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.voxyFluidWork"));
    private final Map<BlockPos,BlockState> originals=new LinkedHashMap<>();
    private final Map<Long,Boolean> forced=new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel world,oldLevel;
    private ServerPlayer player;
    private Vec3 oldPosition;
    private net.minecraft.nbt.Tag oldRoofPermission;
    private GameType oldMode;
    private float oldYaw,oldPitch;
    private boolean oldGravity,oldInvulnerable,oldFrozen,installed,cleaned;
    private String mode="",phase="waiting";
    private int stage,age;

    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;world=s.getLevel(Level.NETHER);oldFrozen=s.tickRateManager().isFrozen();});
        ServerTickEvents.END_SERVER_TICK.register(s->{if(s==server)tick();});
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(s==server)cleanup();});
    }
    private void tick(){
        if(cleaned)return;
        try{
            if(++age>14000)throw new IllegalStateException("fluid fixture timed out");
            if(Files.exists(WORK.resolve("finish"))){cleanup();return;}
            var connected=server.getPlayerList().getPlayerByName("GV2VoxyFluid");
            if(connected==null)return;
            player=connected;
            if(oldPosition==null){
                oldLevel=(ServerLevel)player.level();oldPosition=player.position();oldMode=player.gameMode.getGameModeForPlayer();
                oldYaw=player.getYRot();oldPitch=player.getXRot();oldGravity=player.isNoGravity();oldInvulnerable=player.isPermanentlyInvulnerable();
                var previous=playerTag().getCompoundOrEmpty(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget.NBT_ATTACHMENT_KEY)
                        .get("govnoshevanie2:nether_roof_trip");
                oldRoofPermission=previous==null?null:previous.copy();
                server.tickRateManager().setFrozen(true);install();
            }
            String wanted=Files.readString(WORK.resolve("mode.txt")).trim();
            if(!wanted.equals(mode)){
                mode=wanted;stage=0;
                player.setGameMode(GameType.SPECTATOR);player.setNoGravity(true);player.setPermanentlyInvulnerable(true);
                roofPermission(true);
                player.teleportTo(world,.5,160,236.5,Set.of(),0,0,false);
                if(!NetherRoofAccess.allow(player))throw new IllegalStateException("fluid fixture roof permission was not granted");
                publish("near");return;
            }
            Path command=WORK.resolve("command.txt");
            if(!Files.exists(command))return;
            String value=Files.readString(command).trim();Files.delete(command);
            if(value.equals("fail"))throw new IllegalStateException("fluid client probe failed");
            if(stage==0&&value.equals("near_done")){
                player.teleportTo(world,.5,160,128.5,Set.of(),0,0,false);stage=1;publish("far");
            }else if(stage==1&&value.equals("far_done")){restorePlayer();stage=2;publish("complete");}
        }catch(Throwable failure){
            System.err.println("GV2_VOXY_FLUID failure="+failure);
            try{Files.writeString(WORK.resolve("error.txt"),failure.toString());}catch(Exception ignored){}
            cleanup();
        }
    }
    private void install(){
        installed=true;
        // Above the Nether roof: genuine Nether rendering with no occluding terrain
        // between the unloaded LOD wall and the distant camera.
        for(int x=-24;x<24;x++)for(int z=252;z<=259;z++)for(int y=157;y<=165;y++){
            int band=(x+24)/8,fluidLevel=new int[]{0,1,7}[band%3];
            BlockState state=Blocks.AIR.defaultBlockState();
            if(z>=256&&y<=164)state=(band<3?Blocks.CRIMSON_NYLIUM:Blocks.NETHERRACK).defaultBlockState();
            if(y==158&&z<256)state=Blocks.NETHERRACK.defaultBlockState();
            if(y==159&&z<256)state=Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL,fluidLevel);
            // Side gaps expose the fluid's partial-height face beside solid walls.
            if((x+24)%8==0&&z==255&&y==159)state=Blocks.NETHERRACK.defaultBlockState();
            set(new BlockPos(x,y,z),state);
        }
        for(var entry:forced.entrySet())if(!entry.getValue()){
            var cp=net.minecraft.world.level.ChunkPos.unpack(entry.getKey());world.setChunkForced(cp.x(),cp.z(),false);
        }
    }
    private void set(BlockPos pos,BlockState state){
        long key=new net.minecraft.world.level.ChunkPos(pos.getX()>>4,pos.getZ()>>4).pack();
        if(!forced.containsKey(key)){
            boolean was=world.getForceLoadedChunks().contains(key);forced.put(key,was);
            if(!was)world.setChunkForced(pos.getX()>>4,pos.getZ()>>4,true);
        }
        if(world.getBlockEntity(pos)!=null)throw new IllegalStateException("refuse block entity at "+pos);
        originals.putIfAbsent(pos.immutable(),world.getBlockState(pos));world.setBlock(pos,state,Block.UPDATE_CLIENTS);
    }
    private void publish(String next)throws Exception{
        phase=next;Path temp=WORK.resolve("phase.json.tmp");
        Files.writeString(temp,new Gson().toJson(Map.of("phase",phase,"mode",mode)));
        Files.move(temp,WORK.resolve("phase.json"),StandardCopyOption.REPLACE_EXISTING);
    }
    private void cleanup(){
        if(cleaned||server==null)return;cleaned=true;
        try{
            if(installed){
                for(var entry:forced.entrySet()){
                    var cp=net.minecraft.world.level.ChunkPos.unpack(entry.getKey());world.setChunkForced(cp.x(),cp.z(),true);
                }
                for(var e:originals.entrySet())world.setBlock(e.getKey(),e.getValue(),Block.UPDATE_CLIENTS);
                for(var e:originals.entrySet())if(!world.getBlockState(e.getKey()).equals(e.getValue()))throw new IllegalStateException("restore failed "+e.getKey());
                for(var e:forced.entrySet()){
                    var cp=net.minecraft.world.level.ChunkPos.unpack(e.getKey());world.setChunkForced(cp.x(),cp.z(),e.getValue());
                }
            }
            restorePlayer();
            server.tickRateManager().setFrozen(oldFrozen);
            Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(Map.of("passed",true,"blocks_restored",originals.size(),"forced_chunks_restored",true,"roof_permission_restored",true,"dimension","minecraft:the_nether","levels",List.of(0,1,7))));
        }catch(Throwable failure){
            try{Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(Map.of("passed",false,"error",failure.toString())));}catch(Exception ignored){}
        }
    }
    private void restorePlayer(){
        if(player==null||oldPosition==null)return;
        player.setGameMode(oldMode);player.setNoGravity(oldGravity);player.setPermanentlyInvulnerable(oldInvulnerable);
        player.teleportTo(oldLevel,oldPosition.x,oldPosition.y,oldPosition.z,Set.of(),oldYaw,oldPitch,false);
        roofPermission(false);
    }
    private net.minecraft.nbt.CompoundTag playerTag(){
        var saved=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,player.registryAccess());
        player.saveWithoutId(saved);return saved.buildResult();
    }
    private void roofPermission(boolean grant){
        var tag=playerTag();
        var attachments=tag.getCompoundOrEmpty(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget.NBT_ATTACHMENT_KEY);
        if(grant)attachments.putInt("govnoshevanie2:nether_roof_trip",1);
        else if(oldRoofPermission==null)attachments.remove("govnoshevanie2:nether_roof_trip");
        else attachments.put("govnoshevanie2:nether_roof_trip",oldRoofPermission.copy());
        tag.put(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget.NBT_ATTACHMENT_KEY,attachments);
        player.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,player.registryAccess(),tag));
        if(!grant&&!Objects.equals(oldRoofPermission,playerTag().getCompoundOrEmpty(
                net.fabricmc.fabric.api.attachment.v1.AttachmentTarget.NBT_ATTACHMENT_KEY).get("govnoshevanie2:nether_roof_trip")))
            throw new IllegalStateException("fluid fixture roof permission failed to restore");
    }
}
