package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.ticks.TickPriority;
import java.nio.file.*;
import java.util.*;

/** Actual two-process save/restart, loaded-chunk boundary, and pending dispenser tick ownership. */
public final class PistonCargoRestartProbe implements ModInitializer {
    final Path work=Path.of(System.getProperty("gv2.pistonWork"));
    final boolean prepare=System.getProperty("gv2.pistonPhase","prepare").equals("prepare");
    final BlockPos source=new BlockPos(15,300,8),destination=source.east(),piston=source.west();
    final List<String> checks=new ArrayList<>();final List<Long> forced=new ArrayList<>();
    ServerLevel world;int ticks,age;boolean done,arrived,owned;JsonObject saved;
    @Override public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{world=server.overworld();server.tickRateManager().setFrozen(true);
        for(int x=0;x<2;x++){long key=ChunkPos.pack(x,0);if(!world.getForceLoadedChunks().contains(key)){forced.add(key);world.setChunkForced(x,0,true);}}
    });ServerTickEvents.END_SERVER_TICK.register(server->{if(done||world==null)return;try{
        if(++ticks>240)throw new AssertionError("restart probe timeout");
        if(world.getChunkSource().getChunkNow(0,0)==null||world.getChunkSource().getChunkNow(1,0)==null)return;
        if(prepare){setup();return;}
        if(!arrived){resume();return;}
        if(++age==10){verifyTick();cleanup();report("PASS","");}
    }catch(Throwable failure){failure.printStackTrace();cleanup();report("FAIL",failure.toString());}});
    ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done && world!=null){cleanup();report("FAIL","stopped early");}});}
    void setup() throws Exception {
        for(var pos:BlockPos.betweenClosed(new BlockPos(14,299,8),new BlockPos(18,301,8)))
            if(!world.getBlockState(pos).isAir()||world.getBlockEntity(pos)!=null)throw new AssertionError("occupied restart fixture "+pos);
        owned=true;
        var ps=Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING,Direction.EAST);
        world.setBlock(piston,ps,2);world.setBlock(piston.below(),Blocks.REDSTONE_BLOCK.defaultBlockState(),2);
        world.setBlock(destination.below(),Blocks.STONE.defaultBlockState(),2);
        var dispenser=Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING,Direction.EAST).setValue(DispenserBlock.TRIGGERED,true);
        world.setBlock(source,dispenser,2);
        var stack=new ItemStack(Items.DIAMOND,37);stack.set(DataComponents.CUSTOM_NAME,Component.literal("restart-owned-diamonds"));
        ((Container)world.getBlockEntity(source)).setItem(0,stack);
        var expected=world.getBlockEntity(source).saveWithFullMetadata(world.registryAccess());
        world.scheduleTick(source,Blocks.DISPENSER,1,TickPriority.HIGH);
        require(ps.triggerEvent(world,piston,0,Direction.EAST.get3DDataValue()),"native piston begins loaded cross-chunk dispenser move");
        require(world.getBlockEntity(destination) instanceof PistonMovingBlockEntity m && ((PistonCargo)m).gv2$cargo()!=null,"in-flight native moving piston owns the complete cargo");
        require(!(world.getBlockEntity(source) instanceof Container),"source container is inaccessible during movement");
        require(!world.getBlockTicks().hasScheduledTick(source,Blocks.DISPENSER),"source scheduled dispense tick was detached");
        saved=new JsonObject();saved.addProperty("expected",expected.toString());
        var list=new JsonArray();for(long key:forced)list.add(key);saved.add("forced",list);
        Files.writeString(work.resolve("piston-restart-state.json"),saved.toString());
        releaseForces();done=true;
        Files.writeString(work.resolve("piston-restart-prepared.json"),new Gson().toJson(Map.of("status","PASS","checks",checks)));
    }
    void resume() throws Exception {
        saved=JsonParser.parseString(Files.readString(work.resolve("piston-restart-state.json"))).getAsJsonObject();
        require(world.getBlockEntity(destination) instanceof PistonMovingBlockEntity,"real server restart reloads the still-moving block entity");
        var moving=(PistonMovingBlockEntity)world.getBlockEntity(destination);
        require(((PistonCargo)moving).gv2$cargo()!=null,"in-flight carried NBT survived disk save/restart");
        owned=true;
        require(!moving.getUpdateTag(world.registryAccess()).contains(PistonBlockEntities.KEY),"private inventory is absent from client movement update after restart");
        for(int i=0;i<4 && world.getBlockEntity(destination)==moving;i++)PistonMovingBlockEntity.tick(world,destination,world.getBlockState(destination),moving);
        var actual=world.getBlockEntity(destination);
        var expected=TagParser.parseCompoundFully(saved.get("expected").getAsString());
        require(actual!=null && normalized(actual.saveWithFullMetadata(world.registryAccess())).equals(normalized(expected)),"normal native tick completion restores exact original block-entity data after restart");
        require(world.getBlockTicks().hasScheduledTick(destination,Blocks.DISPENSER),"pending dispenser activation follows cargo to the new chunk");
        require(!(world.getBlockEntity(source) instanceof Container),"restart does not recreate a second source inventory");
        arrived=true;world.getServer().tickRateManager().setFrozen(false);
    }
    void verifyTick(){
        var container=(Container)world.getBlockEntity(destination);
        int loose=world.getEntitiesOfClass(ItemEntity.class,new AABB(destination).inflate(12)).stream().filter(e->e.getItem().is(Items.DIAMOND)).mapToInt(e->e.getItem().getCount()).sum();
        require(container.getItem(0).getCount()==36 && loose==1,"one pending activation runs exactly once after restart: 36 stored + 1 dispensed = 37");
    }
    CompoundTag normalized(CompoundTag tag){tag=tag.copy();tag.remove("x");tag.remove("y");tag.remove("z");return tag;}
    void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    void releaseForces(){for(long key:forced){var chunk=ChunkPos.unpack(key);world.setChunkForced(chunk.x(),chunk.z(),false);}forced.clear();}
    void cleanup(){
        if(world==null)return;
        if(owned && world.getChunkSource().getChunkNow(1,0)!=null){
            var be=world.getBlockEntity(destination);if(be instanceof Container c)c.clearContent();
            if(be instanceof PistonCargo cargo)cargo.gv2$cargo(null);
            for(var item:world.getEntitiesOfClass(ItemEntity.class,new AABB(destination).inflate(12)))if(item.getItem().is(Items.DIAMOND))item.discard();
            for(var pos:BlockPos.betweenClosed(new BlockPos(14,299,8),new BlockPos(18,301,8)))world.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
        }
        world.getServer().tickRateManager().setFrozen(false);releaseForces();
    }
    void report(String status,String error){done=true;try{Files.writeString(work.resolve("piston-restart-result.json"),new Gson().toJson(Map.of("status",status,"checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}}
}
