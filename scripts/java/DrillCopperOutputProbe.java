package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Native inventory conservation and a real ordinary miner work cycle. */
public final class DrillCopperOutputProbe implements ModInitializer {
    private ServerLevel level;private BlockPos core,ordinary,near,far,target,front;
    private final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();
    private final Set<UUID> initial=new HashSet<>();
    private final List<String> checks=new ArrayList<>();
    private final MechanismMiner.State miner=new MechanismMiner.State();
    private int age,stage;private boolean finished,forced;private ChunkPos chunk;
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished||++age<60)return;
        try{
            if(age>250)throw new AssertionError("miner output timeout");
            if(level==null){
                level=server.overworld();var spawn=level.getRespawnData().pos();chunk=new ChunkPos(spawn.getX()>>4,spawn.getZ()>>4);
                forced=!level.getForceLoadedChunks().contains(chunk.pack());if(forced)level.setChunkForced(chunk.x(),chunk.z(),true);
                return;
            }
            if(level.getChunkSource().getChunkNow(chunk.x(),chunk.z())==null)return;
            if(stage==0){
                core=new BlockPos(chunk.getMinBlockX()+8,level.getMaxY()-10,chunk.getMinBlockZ()+8);
                ordinary=core.east(2);near=core.north(2);far=core.north(5);front=core.east();target=core.offset(-3,-1,-3);
                for(var entity:level.getEntitiesOfClass(ItemEntity.class,area()))initial.add(entity.getUUID());
                put(ordinary,Blocks.BARREL.defaultBlockState());put(near,Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState());
                put(target,Blocks.STONE.defaultBlockState());stage=1;
            }
            if(stage==1){
                MechanismMiner.work(level,core,miner,ports());
                if(!level.getBlockState(target).isAir())return;
                require(count(container(near),Items.COBBLESTONE)==1&&count(container(ordinary),Items.COBBLESTONE)==0&&loose()==0,"ordinary miner work cycle stores one native stone drop only in copper chest");
                checks.add("Actual MechanismMiner.work cycle: native stone break, copper output and empty nearby barrel");
                variants();overflow();replacement();doubleChest();living();otherMachines();
                finish("");
            }
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}
    });}
    private List<MechanismMiner.Port> ports(){return List.of(new MechanismMiner.Port(ordinary,Direction.WEST),new MechanismMiner.Port(near,Direction.SOUTH),new MechanismMiner.Port(far,Direction.SOUTH));}
    private void variants(){
        int variants=0;
        for(var block:BuiltInRegistries.BLOCK)if(block.defaultBlockState().is(net.minecraft.tags.BlockTags.COPPER_CHESTS)){
            put(near,block.defaultBlockState());var offered=new ItemStack(Items.RAW_IRON,7);
            require(MechanismMiner.insertIntoNearest(level,ports(),offered,target,true)&&offered.isEmpty(),"native copper variant accepts loot: "+block);
            require(count(container(near),Items.RAW_IRON)==7&&count(container(ordinary),Items.RAW_IRON)==0,"copper variant conserves all seven items");variants++;
        }
        require(variants>=8,"all weathering and wax variants loaded");checks.add("All "+variants+" native copper chest variants accept output, including oxidized and waxed");
        for(var block:List.of(Blocks.CHEST,Blocks.TRAPPED_CHEST,Blocks.BARREL,Blocks.HOPPER,Blocks.FURNACE,Blocks.SHULKER_BOX)){
            put(near,block.defaultBlockState());var offered=new ItemStack(Items.RAW_IRON,7);
            require(!MechanismMiner.insertIntoNearest(level,List.of(new MechanismMiner.Port(near,Direction.UP)),offered,target,true)&&offered.getCount()==7,"ordinary container rejected without consuming loot: "+block);
            require(count(container(near),Items.RAW_IRON)==0,"ordinary container stays empty: "+block);
        }
        checks.add("Chest, trapped chest, barrel, hopper, furnace and shulker rejected without consuming offered items");
    }
    private void overflow(){
        put(near,Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState());put(far,Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState());
        fill(container(near));container(near).setItem(0,new ItemStack(Items.COBBLESTONE,61));
        var offered=new ItemStack(Items.COBBLESTONE,10);var sorted=MechanismMiner.orderedContainers(level,core,ports());
        require(MechanismMiner.insertIntoNearest(level,sorted,offered,target,true)&&offered.isEmpty(),"overflow reaches next copper chest");
        require(container(near).getItem(0).getCount()==64&&count(container(far),Items.COBBLESTONE)==7,"three items fill nearer chest and exactly seven reach farther chest");
        fill(container(far));put(target,Blocks.STONE.defaultBlockState());
        require(MechanismMiner.harvestOne(level,target,Blocks.STONE.defaultBlockState(),null,new MechanismMiner.State(),Vec3.atCenterOf(core),sorted,new ItemStack(Items.DIAMOND_PICKAXE),true),"native overflow harvest succeeds");
        require(loose()==1&&count(container(ordinary),Items.COBBLESTONE)==0,"full copper chests spill exactly one native drop instead of using barrel");removeLoose();
        put(target,Blocks.STONE.defaultBlockState());
        require(MechanismMiner.harvestOne(level,target,Blocks.STONE.defaultBlockState(),null,new MechanismMiner.State(),Vec3.atCenterOf(core),List.of(new MechanismMiner.Port(ordinary,Direction.WEST)),new ItemStack(Items.DIAMOND_PICKAXE),true),"harvest without copper output succeeds");
        require(loose()==1&&count(container(ordinary),Items.COBBLESTONE)==0,"no copper chest spills exactly one item");removeLoose();
        checks.add("Nearest-first partial distribution conserves3+7 items; full or absent copper chest drops exactly one native cobblestone and never fills barrel");
    }
    private void replacement(){
        put(near,Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState());var cached=MechanismMiner.orderedContainers(level,core,ports());
        put(near,Blocks.BARREL.defaultBlockState());var offered=new ItemStack(Items.RAW_IRON,2);
        require(!MechanismMiner.insertIntoNearest(level,cached,offered,target,true)&&offered.getCount()==2&&count(container(near),Items.RAW_IRON)==0,"cached copper port changed to barrel is rechecked before insertion");
        var remote=new BlockPos(2_000_008,100,2_000_008);require(!level.hasChunkAt(remote),"unloaded endpoint fixture");
        require(!MechanismMiner.insertIntoNearest(level,List.of(new MechanismMiner.Port(remote,Direction.UP)),offered,target,true)&&!level.hasChunkAt(remote),"insertion does not load a missing endpoint chunk");
        checks.add("Cached copper-to-barrel replacement rejects new items; distant unloaded endpoint remains unloaded");
    }
    private void doubleChest(){
        var state=Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState().setValue(ChestBlock.TYPE,ChestType.LEFT).setValue(ChestBlock.FACING,Direction.NORTH);
        var mate=ChestBlock.getConnectedBlockPos(near,state);put(near,state);put(mate,state.setValue(ChestBlock.TYPE,ChestType.RIGHT));
        fill(container(near));var offered=new ItemStack(Items.RAW_IRON,40);
        require(MechanismMiner.insertIntoNearest(level,List.of(new MechanismMiner.Port(near,Direction.SOUTH)),offered,target,true)&&offered.isEmpty(),"native double copper chest accepts into its other half");
        require(count(container(mate),Items.RAW_IRON)==40,"double chest conserves40 items");checks.add("Native double copper chest routes40 items into free connected half");
    }
    private void living(){
        put(front,Blocks.BARREL.defaultBlockState());MachineInventory.outputFromFace(level,core,Direction.EAST,new ItemStack(Items.RAW_GOLD,9),true);
        require(count(container(front),Items.RAW_GOLD)==0&&loose()==9,"living output rejects barrel and drops all nine items");removeLoose();
        put(front,Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState());MachineInventory.outputFromFace(level,core,Direction.EAST,new ItemStack(Items.RAW_GOLD,9),true);
        require(count(container(front),Items.RAW_GOLD)==9&&loose()==0,"living output inserts all nine items into copper chest");
        fill(container(front));MachineInventory.outputFromFace(level,core,Direction.EAST,new ItemStack(Items.RAW_GOLD,9),true);
        require(loose()==9,"living full copper output drops all nine items");removeLoose();
        checks.add("Living-drill face output: barrel rejected, copper accepts9, full copper drops9; no lost or duplicated items");
    }
    private void otherMachines(){
        put(front,Blocks.BARREL.defaultBlockState());MachineInventory.outputFromFace(level,core,Direction.EAST,new ItemStack(Items.RAW_GOLD,3));
        require(count(container(front),Items.RAW_GOLD)==3,"ordinary machine face output still supports barrels");
        var offered=new ItemStack(Items.OAK_LOG,4);
        require(!MechanismMiner.insertIntoNearest(level,List.of(new MechanismMiner.Port(ordinary,Direction.WEST)),offered,target)&&offered.getCount()==4&&count(container(ordinary),Items.OAK_LOG)==0,"shared miner/saw output rejects barrels without consuming offered items");
        checks.add("Unrelated machine face output retains barrels; default miner/saw insertion remains copper-only");
    }
    private Container container(BlockPos pos){return (Container)level.getBlockEntity(pos);}
    private int count(Container container,Item item){int count=0;for(int slot=0;slot<container.getContainerSize();slot++)if(container.getItem(slot).is(item))count+=container.getItem(slot).getCount();return count;}
    private void fill(Container container){container.clearContent();for(int slot=0;slot<container.getContainerSize();slot++)container.setItem(slot,new ItemStack(Items.COBBLESTONE,64));container.setChanged();}
    private AABB area(){return new AABB(core).inflate(9);}
    private int loose(){return level.getEntitiesOfClass(ItemEntity.class,area(),item->!initial.contains(item.getUUID())).stream().mapToInt(item->item.getItem().getCount()).sum();}
    private void removeLoose(){for(var item:level.getEntitiesOfClass(ItemEntity.class,area(),entity->!initial.contains(entity.getUUID())))item.discard();}
    private void put(BlockPos pos,BlockState state){
        if(!saved.containsKey(pos)){require(level.getBlockEntity(pos)==null,"fixture must not overwrite existing inventory");saved.put(pos.immutable(),level.getBlockState(pos));}
        if(level.getBlockEntity(pos) instanceof Container container)container.clearContent();
        level.setBlock(pos,state,2);
    }
    private void finish(String error){
        if(finished)return;finished=true;
        try{miner.stopLaser();if(core!=null)removeLoose();saved.forEach((pos,state)->{if(level.getBlockEntity(pos) instanceof Container c)c.clearContent();level.setBlock(pos,state,2);});if(forced)level.setChunkForced(chunk.x(),chunk.z(),false);
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));
        }catch(Exception failure){throw new RuntimeException(failure);}
    }
    private static void require(boolean good,String message){if(!good)throw new AssertionError(message);}
}
