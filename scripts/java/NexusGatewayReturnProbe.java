package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Native gateway destination hook, branch restoration and real ServerPlayer teleport API. */
public final class NexusGatewayReturnProbe implements ModInitializer {
    private static final BlockPos A=new BlockPos(8,40,8),B=new BlockPos(80,40,8);
    private final List<String> checks=new ArrayList<>();
    private final List<ServerLevel> forced=new ArrayList<>();
    private NexusRuntimeProbeAccess manager;
    private NexusWorlds.World root,child;
    private CompletableFuture<?> loading;
    private ServerPlayer player;
    private int age,stage;
    private boolean finished;
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished||++age<80)return;
        try{
            if(age>2400)throw new AssertionError("gateway return timeout stage="+stage);
            if(manager==null){
                manager=(NexusRuntimeProbeAccess)(Object)NexusRuntimeProbeAccess.nexus$servers().get(server);
                if(manager==null)return;
                root=manager.nexus$reserve(Level.OVERWORLD,A);
                var other=manager.nexus$reserve(Level.OVERWORLD,B);
                child=manager.nexus$reserve(root.profile.dimension(),A);
                var sibling=manager.nexus$reserve(root.profile.dimension(),B);
                var foreign=manager.nexus$reserve(other.profile.dimension(),A);
                var grandchild=manager.nexus$reserve(child.profile.dimension(),A);
                require(manager.nexus$entrances().get(root.profile.id()).equals(new NexusWorlds.Endpoint(Level.OVERWORLD,A)),"first Nexus lost exact OW entrance");
                require(manager.nexus$entrances().get(child.profile.id()).equals(new NexusWorlds.Endpoint(root.profile.dimension(),A)),"second Nexus exit skips parent");
                require(manager.nexus$entrances().get(sibling.profile.id()).equals(new NexusWorlds.Endpoint(root.profile.dimension(),B)),"sibling exit lost its own portal coordinates");
                require(manager.nexus$entrances().get(foreign.profile.id()).equals(new NexusWorlds.Endpoint(other.profile.dimension(),A)),"same coordinates in different parents alias a return route");
                require(manager.nexus$entrances().get(grandchild.profile.id()).equals(new NexusWorlds.Endpoint(child.profile.dimension(),A)),"third Nexus exit skips a level");
                require(manager.nexus$worlds().size()==6,"restart allocated new destinations for known portals");
                checks.add("six branch destinations: first returns to OW; siblings retain distinct portal coordinates; same coordinates in different parents remain distinct; third returns to second");
                manager.nexus$open(root);manager.nexus$open(child);
                loading=load(server.overworld());stage=1;return;
            }
            if(loading!=null){if(!loading.isDone())return;loading.join();loading=null;}
            if(stage==1){surface(server.overworld());loading=load(root.level);stage=2;return;}
            if(stage==2){surface(root.level);loading=load(child.level);stage=3;return;}
            if(stage==3){
                surface(child.level);
                for(var level:List.copyOf(forced)){level.getChunkSource().updateChunkForced(new ChunkPos(0,0),false);forced.remove(level);}
                player=ProbeActors.create(child.level,new GameProfile(UUID.randomUUID(),"GV2GateReturn"));
                player.setPos(8.5,child.level.getMaxY()-10,8.5);player.setGameMode(GameType.SURVIVAL);
                player.getInventory().setItem(0,new ItemStack(Items.DIAMOND,3));
                player.setDeltaMovement(new Vec3(1,-8,0));player.fallDistance=100;
                enter(child.level);enter(child.level);stage=4;return;
            }
            if(stage==4&&player.level()==root.level){
                arrival(root.level);checks.add("native gateway hook returns ServerPlayer from second Nexus to safe exposed ground near its parent portal; no portal rebound, velocity/fall damage or inventory loss");
                enter(root.level);stage=5;return;
            }
            if(stage==5&&player.level()==server.overworld()){
                arrival(server.overworld());checks.add("next native gateway returns from first Nexus to safe OW ground near its own entrance; async chunk tickets released");
                finish(server,"");
            }
        }catch(Throwable failure){failure.printStackTrace();finish(server,failure.toString());}
    });}
    private CompletableFuture<?> load(ServerLevel level){
        var chunk=new ChunkPos(0,0);require(!level.getForceLoadedChunks().contains(chunk.pack()),"unexpected retained fixture force ticket");
        level.getChunkSource().updateChunkForced(chunk,true);forced.add(level);
        return level.getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true);
    }
    private static void surface(ServerLevel level){
        int floor=level.getMaxY()-12;
        for(int z=2;z<=14;z++)for(int x=2;x<=14;x++){
            level.setBlock(new BlockPos(x,floor,z),Blocks.STONE.defaultBlockState(),2);
            for(int y=floor+1;y<level.getMaxY();y++)level.setBlock(new BlockPos(x,y,z),Blocks.AIR.defaultBlockState(),2);
        }
        for(int z=7;z<=9;z++)for(int x=7;x<=9;x++)level.setBlock(new BlockPos(x,floor+1,z),Blocks.END_PORTAL.defaultBlockState(),2);
        level.setBlock(new BlockPos(10,floor,8),Blocks.MAGMA_BLOCK.defaultBlockState(),2);
        level.setBlock(new BlockPos(8,floor+1,6),Blocks.WATER.defaultBlockState(),2);
    }
    private void enter(ServerLevel source){
        var transition=((EndGatewayBlock)Blocks.END_GATEWAY).getPortalDestination(source,player,player.blockPosition());
        require(transition==null,"gateway performed a synchronous unsafe teleport");
    }
    private void arrival(ServerLevel level){
        var pos=player.blockPosition();var floor=level.getBlockState(pos.below());
        require(Math.abs(pos.getX()-8)<=8&&Math.abs(pos.getZ()-8)<=8,"return landed far from exact entrance");
        require(pos.getY()==level.getMaxY()-11,"return used stored underground portal height instead of surface");
        require(floor.isCollisionShapeFullBlock(level,pos.below())&&floor.getFluidState().isEmpty()&&!EntityTypes.PLAYER.isBlockDangerous(floor)&&!floor.is(Blocks.MAGMA_BLOCK),"return has unsafe floor");
        for(var body:List.of(pos,pos.above())){
            var state=level.getBlockState(body);
            require(state.getFluidState().isEmpty()&&state.getCollisionShape(level,body).isEmpty()&&!state.is(Blocks.END_PORTAL)&&!state.is(Blocks.END_GATEWAY),"return body obstructed or re-enters portal");
        }
        require(player.getDeltaMovement().lengthSqr()==0&&player.fallDistance==0,"gateway retained falling motion/damage");
        require(player.getInventory().getItem(0).is(Items.DIAMOND)&&player.getInventory().getItem(0).getCount()==3,"gateway lost player inventory");
        require(!level.getForceLoadedChunks().contains(new ChunkPos(0,0).pack()),"arrival retained its temporary chunk ticket");
    }
    private void finish(MinecraftServer server,String error){
        if(finished)return;finished=true;
        if(player!=null)player.discard();
        for(var level:forced)level.getChunkSource().updateChunkForced(new ChunkPos(0,0),false);forced.clear();
        try{Files.writeString(Path.of(System.getProperty("gv2.gatewayReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}
        catch(Exception failure){throw new RuntimeException(failure);}
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
