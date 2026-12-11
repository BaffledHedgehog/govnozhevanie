package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.nio.file.*;
import java.util.*;

/** A real vanilla client climbs a generated hole and performs two native portal round trips. */
public final class NetherRoofTravelFixture implements ModInitializer {
    final Path file=Path.of(System.getProperty("gv2.bloomWork")).resolve("roof-access-state.json");
    final IdentityHashMap<ServerLevel,Map<BlockPos,BlockState>> old=new IdentityHashMap<>();
    final List<String> checks=new ArrayList<>();
    ServerPlayer player;ServerLevel nether,overworld;BlockPos hole,netherPortal,overPortal,illegal;
    int ticks,stage,age,trips;boolean done;
    public void onInitialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{try{
            if(done)return;
            if(player==null){player=server.getPlayerList().getPlayerByName("GV2BloomCheck");if(player==null)return;if(!Files.exists(file.resolveSibling("roof-access-ready"))||!player.connection.hasClientLoaded()){player=null;return;}setup(server);}
            if(++ticks>2400)throw new AssertionError("roof travel timeout at stage "+stage+", dimension="+player.level().dimension()+", y="+player.getY());
            if(stage==1 && player.level()==nether && player.getY()>128.4){
                require(NetherRoofAccess.allow(player),"real client flight through the generated shaft earns access");
                write("portal");enter(nether,netherPortal);stage=2;
            }else if(stage==2 && player.level()==overworld){
                require(true,"native Nether portal exit reaches the Overworld");
                move(overworld,overPortal.offset(0,0,3));age=0;stage=3;
            }else if(stage==3 && ++age>=20 && player.connection.hasClientLoaded()){
                player.setPortalCooldown(0);enter(overworld,overPortal);stage=4;
            }else if(stage==4 && player.level()==nether){
                if(!player.connection.hasClientLoaded())return;
                require(player.getY()>=128 && NetherRoofAccess.allow(player),"native portal return keeps earned roof access (round trip "+(++trips)+")");
                if(trips<2){move(nether,netherPortal.offset(0,0,3));age=0;stage=5;}
                else{move(nether,new BlockPos(hole.getX(),124,hole.getZ()));age=0;stage=6;}
            }else if(stage==5 && ++age>=20 && player.connection.hasClientLoaded()){
                player.setPortalCooldown(0);enter(nether,netherPortal);stage=2;
            }else if(stage==6 && ++age>=10){
                require(!NetherRoofAccess.allow(player),"returning below the roof revokes the trip");
                move(nether,new BlockPos(hole.getX(),130,hole.getZ()));age=0;stage=7;
            }else if(stage==7 && ++age>=15){
                require(player.getY()<128 && !NetherRoofAccess.allow(player),"server teleport above the natural shaft still triggers rescue without a fresh physical crossing");
                done=true;write("done");
            }
        }catch(Throwable failure){failure.printStackTrace();done=true;try{write("error",failure.toString());}catch(Exception e){throw new RuntimeException(e);}}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{for(var level:old.entrySet())for(var block:level.getValue().entrySet())level.getKey().setBlock(block.getKey(),block.getValue(),3);});
    }
    void setup(net.minecraft.server.MinecraftServer server)throws Exception{
        nether=server.getLevel(Level.NETHER);overworld=server.overworld();hole=NetherRoofHoles.candidate(nether,-1,-1);
        nether.getChunk(hole.getX()>>4,hole.getZ()>>4);
        require(NetherRoofHoles.isHole(nether,hole.getX(),hole.getZ()),"real-client fixture uses a naturally generated five-air-block shaft");
        netherPortal=new BlockPos(hole.getX()+5,129,hole.getZ());overPortal=new BlockPos(netherPortal.getX()*8,200,netherPortal.getZ()*8);
        portal(nether,netherPortal);portal(overworld,overPortal);
        var first=NetherPortalLinks.endpointAt(nether,netherPortal);var second=NetherPortalLinks.endpointAt(overworld,overPortal);
        require(first!=null && second!=null,"both native portal rectangles are valid");
        NetherPortalLinks.remember(player,first,second);
        illegal=new BlockPos(hole.getX()+10,130,hole.getZ()+3);
        for(int y=120;y<=126;y++)put(nether,new BlockPos(illegal.getX(),y,illegal.getZ()),Blocks.AIR.defaultBlockState());
        put(nether,new BlockPos(illegal.getX(),119,illegal.getZ()),Blocks.STONE.defaultBlockState());
        put(nether,new BlockPos(illegal.getX(),127,illegal.getZ()),Blocks.BEDROCK.defaultBlockState());
        put(nether,new BlockPos(hole.getX(),122,hole.getZ()),Blocks.STONE.defaultBlockState());
        player.setGameMode(GameType.CREATIVE);player.getAbilities().flying=true;player.onUpdateAbilities();
        player.teleportTo(nether,hole.getX()+.5,126.5,hole.getZ()+.5,Set.of(),0,0,false);
        stage=1;write("climb");
    }
    void portal(ServerLevel level,BlockPos origin){
        for(int x=-1;x<=2;x++)for(int y=-1;y<=3;y++) if(x==-1||x==2||y==-1||y==3)
            put(level,origin.offset(x,y,0),Blocks.OBSIDIAN.defaultBlockState());
        for(int x=0;x<=1;x++)for(int y=0;y<=2;y++)
            put(level,origin.offset(x,y,0),Blocks.NETHER_PORTAL.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_AXIS,Direction.Axis.X));
    }
    void put(ServerLevel level,BlockPos pos,BlockState state){if(level.getBlockEntity(pos)!=null)throw new AssertionError("fixture would replace an existing block entity");old.computeIfAbsent(level,l->new LinkedHashMap<>()).putIfAbsent(pos,level.getBlockState(pos));level.setBlock(pos,state,2);}
    void enter(ServerLevel level,BlockPos pos){player.setPortalCooldown(0);move(level,pos);}
    void move(ServerLevel level,BlockPos pos){player.teleportTo(level,pos.getX()+.5,pos.getY()+.1,pos.getZ()+.5,Set.of(),0,0,false);}
    void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    void write(String phase)throws Exception{write(phase,"");}
    void write(String phase,String error)throws Exception{Files.writeString(file,new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("phase",phase,"error",error,"checks",checks,"ticks",ticks)));}
}
