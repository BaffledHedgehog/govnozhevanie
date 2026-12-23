package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import java.nio.file.*;
import java.util.*;

/** Native piston links and no-dup terminal inventory regressions. */
public final class PistonLinksProbe implements ModInitializer {
 private final List<String> checks=new ArrayList<>();
 private final Map<BlockPos,BlockState> old=new LinkedHashMap<>();
 private final BlockPos piston=new BlockPos(2,300,4),source=piston.east(),destination=source.east(),peer=new BlockPos(12,300,4);
 private ServerLevel level;private boolean forced,done;private int age;
 @Override public void onInitialize(){
  ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();forced=level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));level.setChunkForced(0,0,true);level.getChunk(0,0);});
  ServerTickEvents.END_SERVER_TICK.register(server->{if(done||++age<40)return;done=true;String error="";
   try{run();}catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
   finally{for(var p:List.copyOf(old.keySet()))if(level.getBlockEntity(p) instanceof PistonMovingBlockEntity moving)moving.finalTick();old.forEach((p,state)->level.setBlock(p,state,2));if(!forced)level.setChunkForced(0,0,false);
    try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}
   }
  });
 }
 private void set(BlockPos pos,BlockState state){if(!old.containsKey(pos)){if(level.getBlockEntity(pos)!=null)throw new AssertionError("occupied fixture");old.put(pos.immutable(),level.getBlockState(pos));}level.setBlock(pos,state,2);}
 private void require(boolean value,String detail){if(!value)throw new AssertionError(detail);checks.add(detail);}
 private void prepare(Block block){set(piston,Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING,Direction.EAST));set(piston.north(),Blocks.REDSTONE_BLOCK.defaultBlockState());set(source,block.defaultBlockState());set(destination,Blocks.AIR.defaultBlockState());set(destination.east(),Blocks.AIR.defaultBlockState());}
 private PistonMovingBlockEntity push(){require(level.getBlockState(piston).triggerEvent(level,piston,0,Direction.EAST.get3DDataValue()),"native piston extension succeeds");require(level.getBlockEntity(destination) instanceof PistonMovingBlockEntity,"native moving carrier exists");return (PistonMovingBlockEntity)level.getBlockEntity(destination);}
 private void reset(){set(piston.north(),Blocks.AIR.defaultBlockState());set(piston,Blocks.AIR.defaultBlockState());set(source,Blocks.AIR.defaultBlockState());set(destination,Blocks.AIR.defaultBlockState());}
 private void run(){
  for(int iteration=0;iteration<2;iteration++){
   prepare(Content.LASER_EXCHANGER);set(peer,Content.LASER_EXCHANGER.defaultBlockState());LaserExchangers.connect(level,source,peer);
   var moving=push();require(LaserExchangers.peer(level,destination.asLong())==peer.asLong()&&LaserExchangers.peer(level,peer.asLong())==destination.asLong(),"laser pair relocates symmetrically before settlement");
   set(destination.south(),Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());CopperNetworks.get(level).tick();
   require(LaserExchangers.peer(level,destination.asLong())==peer.asLong(),"topology rebuilding during motion preserves remote link");
   moving.finalTick();require(level.getBlockState(destination).is(Content.LASER_EXCHANGER),"forced zero-tick settlement restores exchanger");
   require(LaserExchangers.peer(level,destination.asLong())==peer.asLong(),"settlement retains link");
   set(destination,Blocks.AIR.defaultBlockState());require(LaserExchangers.peer(level,peer.asLong())==Long.MIN_VALUE,"actual break removes both link ends");reset();set(peer,Blocks.AIR.defaultBlockState());
  }
  prepare(Content.LASER_EXCHANGER);set(peer,Content.LASER_EXCHANGER.defaultBlockState());LaserExchangers.connect(level,source,peer);set(destination,Blocks.OBSIDIAN.defaultBlockState());
  require(!level.getBlockState(piston).triggerEvent(level,piston,0,Direction.EAST.get3DDataValue()),"blocked native operation fails");require(LaserExchangers.peer(level,source.asLong())==peer.asLong(),"failed movement preserves original identity");set(source,Blocks.AIR.defaultBlockState());reset();set(peer,Blocks.AIR.defaultBlockState());
  var profile=new GameProfile(UUID.randomUUID(),"GV2PistonLinks");var player=ProbeActors.create(level,profile);new ProbePackets(player);
  try{
   player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
   BlockPos compassSource=null;
   for(int y=300;y>268 && compassSource==null;y--){
    var candidate=new BlockPos(6,y,9);boolean free=true;
    for(int x=-1;x<=3;x++)for(int dy=-1;dy<=0;dy++)free&=level.getBlockState(candidate.offset(x,dy,0)).isAir()&&level.getBlockEntity(candidate.offset(x,dy,0))==null;
    if(!free)continue;
    var legacy=PistonCompassProbe.legacy(level,candidate);MovingLodestones.refresh(level,legacy);
    if(!legacy.has(DataComponents.CUSTOM_DATA))compassSource=candidate;
   }
   require(compassSource!=null,"bounded fixture selects a fresh legacy identity origin");
   for(int x=-1;x<=3;x++)for(int y=-1;y<=0;y++)set(compassSource.offset(x,y,0),Blocks.AIR.defaultBlockState());
   checks.addAll(PistonCompassProbe.run(level,player,compassSource));
   BlockPos receiver=new BlockPos(12,300,12);set(receiver,Content.REDSTONE_RECEIVER.defaultBlockState());
   prepare(Content.REDSTONE_TRANSMITTER);var compass=new ItemStack(Items.COMPASS);compass.set(DataComponents.LODESTONE_TRACKER,new LodestoneTracker(Optional.of(GlobalPos.of(level.dimension(),receiver)),false));
   WirelessRedstone.use(level,source,false,player,compass);require(compass.getCount()==1,"bound compass remains reusable after transmitter link");
   int before=level.getEntitiesOfClass(ItemEntity.class,new AABB(piston).inflate(8)).size();var moving=push();
   require(level.getEntitiesOfClass(ItemEntity.class,new AABB(piston).inflate(8)).size()==before,"transmitter motion does not drop its compass");moving.finalTick();
   WirelessRedstone.use(level,destination,false,player,ItemStack.EMPTY);
   var drops=level.getEntitiesOfClass(ItemEntity.class,new AABB(destination).inflate(2),e->e.getItem().is(Items.COMPASS));
   require(drops.isEmpty()&&compass.getCount()==1,"moved virtual transmitter never duplicates reusable compass on unlink");reset();
   prepare(Content.REDSTONE_RECEIVER);set(destination,Content.REDSTONE_TRANSMITTER.defaultBlockState());
   compass=new ItemStack(Items.COMPASS);compass.set(DataComponents.LODESTONE_TRACKER,new LodestoneTracker(Optional.of(GlobalPos.of(level.dimension(),source)),false));WirelessRedstone.use(level,destination,false,player,compass);
   moving=push();var second=(PistonMovingBlockEntity)level.getBlockEntity(destination.east());require(second!=null,"linked transmitter and receiver both move in one native chain");
   moving.finalTick();second.finalTick();require(level.getBlockState(destination).is(Content.REDSTONE_RECEIVER),"receiver moves and settles as a receiver");
   var linked=level.getServer().overworld().getDataStorage().computeIfAbsent(WirelessRedstone.Data.TYPE).slots.get(GlobalPos.of(level.dimension(),destination.east()));
   require(linked!=null&&linked.getFirst().compass().get(DataComponents.LODESTONE_TRACKER).target().orElseThrow().equals(GlobalPos.of(level.dimension(),destination)),"atomic mixed endpoint move retargets the virtual compass snapshot");
   WirelessRedstone.use(level,destination.east(),false,player,ItemStack.EMPTY);
   drops=level.getEntitiesOfClass(ItemEntity.class,new AABB(destination.east()).inflate(2),e->e.getItem().is(Items.COMPASS));
   require(drops.isEmpty()&&compass.getCount()==1,"atomic mixed endpoint move does not duplicate reusable compass on unlink");set(destination.east(),Blocks.AIR.defaultBlockState());reset();
  }finally{player.getInventory().clearContent();player.discard();}
 }
}
