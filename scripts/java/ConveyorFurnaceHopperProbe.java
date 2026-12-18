package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native hopper contact races against conveyor delivery, with exact item conservation. */
public final class ConveyorFurnaceHopperProbe implements ModInitializer {
    private static final BlockPos BELT=new BlockPos(8,280,8);
    private static final AABB AREA=new AABB(BELT).inflate(4);
    private final Map<BlockPos,BlockState> originals=new LinkedHashMap<>();
    private final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    private final List<ItemEntity> owned=new ArrayList<>();
    private Set<UUID> initialItems;
    private ServerLevel level;
    private boolean forced,done;
    private int age;
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();forced=level.getForceLoadedChunks().contains(0L);level.setChunkForced(0,0,true);level.getChunk(0,0);});
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done || ++age<40)return;done=true;String error="";
            initialItems=new HashSet<>();level.getEntitiesOfClass(ItemEntity.class,AREA).forEach(item->initialItems.add(item.getUUID()));
            try { run(); } catch(Throwable failure) { failure.printStackTrace();error=failure.toString(); }
            finally {
                clear();originals.forEach((p,state)->level.setBlock(p,state,2));
                level.getEntitiesOfClass(ItemEntity.class,AREA).stream().filter(item->!initialItems.contains(item.getUUID())).forEach(ItemEntity::discard);
                if(!forced)level.setChunkForced(0,0,false);
                try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error.isEmpty()&&failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures,"error",error))+"\n"); }
                catch(Exception failure) { throw new RuntimeException(failure); }
            }
        });
    }
    private void run() {
        for(boolean stacked:new boolean[]{true,false})for(Direction direction:Direction.Plane.HORIZONTAL)
            for(boolean enhanced:new boolean[]{false,true})for(int present:new int[]{0,62,64})for(boolean hopperFirst:new boolean[]{true,false}) {
                clear();
                var beltState=Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,direction);
                put(BELT,beltState);
                var output=BELT.relative(direction);var furnacePos=stacked?output.above():output;
                var hopperPos=furnacePos.below();
                put(furnacePos,Blocks.FURNACE.defaultBlockState());
                put(hopperPos,Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING,Direction.DOWN));
                var hopper=(HopperBlockEntity)level.getBlockEntity(hopperPos);
                if(enhanced)HopperEnhancers.install(hopper);
                var furnace=(Container)level.getBlockEntity(furnacePos);
                var material=stacked?Items.COAL:Items.RAW_IRON;int slot=stacked?1:0;
                if(present>0)furnace.setItem(slot,new ItemStack(material,present));
                // A tiny overlap also covers floating-point contact at the furnace/hopper lip.
                var item=spawn(direction,new ItemStack(material,9),stacked?1.01:1-1.0E-7);
                String label=(stacked?"raised":"level")+" "+direction+" enhanced="+enhanced+" stored="+present+" hopperFirst="+hopperFirst;
                if(hopperFirst)HopperBlockEntity.entityInside(level,hopperPos,level.getBlockState(hopperPos),item,hopper);
                Conveyors.work(level,BELT,beltState);
                if(!hopperFirst && !item.isRemoved())HopperBlockEntity.entityInside(level,hopperPos,level.getBlockState(hopperPos),item,hopper);
                if(!item.isRemoved())HopperBlockEntity.addItem(hopper,item);
                int moved=Math.min(9,64-present),remaining=item.isRemoved()?0:item.getItem().getCount();
                check(furnace.getItem(slot).getCount()==present+moved,"correct furnace slot receives available amount: "+label);
                check(hopper.isEmpty(),"lower hopper never steals offered input: "+label);
                check(remaining==9-moved && furnace.getItem(slot).getCount()+count(hopper,material)+remaining==present+9,"partial/full input conserves exact remainder: "+label);
                // Container extraction must keep working, independently of loose-item protection.
                furnace.setItem(2,new ItemStack(Items.IRON_INGOT,3));
                HopperBlockEntity.suckInItems(level,hopper);
                check(count(hopper,Items.IRON_INGOT)>0 && count(hopper,Items.IRON_INGOT)+furnace.getItem(2).getCount()==3,"hopper still extracts native furnace results: "+label);
            }
        for(boolean enhanced:new boolean[]{false,true})for(int control=0;control<3;control++) {
            clear();var direction=Direction.EAST;var output=BELT.east();
            var state=Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,direction);
            put(BELT,state);put(output,Blocks.HOPPER.defaultBlockState());
            var hopper=(HopperBlockEntity)level.getBlockEntity(output);if(enhanced)HopperEnhancers.install(hopper);
            var item=spawn(direction,new ItemStack(Items.COAL,9),1.01);
            if(control!=0){put(output.above(),Blocks.FURNACE.defaultBlockState());Conveyors.markResident(item,BELT,level.getGameTime());}
            if(control==1)put(BELT,Blocks.STONE.defaultBlockState());
            if(control==2)put(output.above(),Blocks.AIR.defaultBlockState());
            HopperBlockEntity.entityInside(level,output,level.getBlockState(output),item,hopper);
            check(item.isRemoved()&&count(hopper,Items.COAL)==9,"legitimate intake survives direct output, removed belt and removed furnace: enhanced="+enhanced+" control="+control);
        }
    }
    private ItemEntity spawn(Direction direction,ItemStack stack,double height) {
        var item=new ItemEntity(level,BELT.getX()+.5+direction.getStepX()*.4,BELT.getY()+height,BELT.getZ()+.5+direction.getStepZ()*.4,stack);
        item.setDeltaMovement(0,0,0);level.addFreshEntity(item);owned.add(item);return item;
    }
    private void clear() {
        owned.forEach(ItemEntity::discard);owned.clear();
        for(var pos:originals.keySet()) { if(level.getBlockEntity(pos) instanceof Container c)c.clearContent();level.setBlock(pos,Blocks.AIR.defaultBlockState(),2); }
    }
    private void put(BlockPos pos,BlockState state) {
        if(!originals.containsKey(pos)){if(level.getBlockEntity(pos)!=null)throw new AssertionError("occupied fixture: "+pos);originals.put(pos,level.getBlockState(pos));}
        if(level.getBlockEntity(pos) instanceof Container container)container.clearContent();level.setBlock(pos,state,2);
    }
    private static int count(Container container,net.minecraft.world.item.Item item) {int total=0;for(int slot=0;slot<container.getContainerSize();slot++)if(container.getItem(slot).is(item))total+=container.getItem(slot).getCount();return total;}
    private void check(boolean passed,String detail) {if(passed)checks.add(detail);else failures.add(detail);}
}
