package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ChunkPos;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.nio.file.Files;
import java.nio.file.Path;

/** Bounded native checks for face output, partial/full containers, and native input slots. */
public final class MachineOutputProbe implements ModInitializer {
    private static final BlockPos BASE=new BlockPos(110,250,110);
    private static final Path REPORT=Path.of(System.getProperty("gv2.machineOutputResult","machine-output.json"));
    private final List<BlockPos> placed=new ArrayList<>();
    private final List<String> checks=new ArrayList<>();
    private final Set<UUID> initialItems=new HashSet<>();
    private ServerLevel level;
    private int waitedTicks;
    private boolean done;

    @Override public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(this::tick);}

    private void tick(MinecraftServer server){
        if(done)return;
        Throwable failure=null;
        try{
            if(level==null)level=server.overworld();
            // Share the frame probe's bounded fixture area and wait for its loaded chunks to tick.
            var chunks=List.of(new ChunkPos(BASE.getX()>>4,BASE.getZ()>>4),
                    new ChunkPos(BASE.getX()>>4,(BASE.getZ()+10)>>4));
            for(var chunk:chunks)if(!level.areEntitiesLoaded(chunk.pack())
                    ||!level.areEntitiesActuallyLoadedAndTicking(chunk)){
                if(++waitedTicks>200)throw new AssertionError("fixture chunks did not become entity ticking");
                return;
            }
            if(level.getChunkSource().getChunkNow(BASE.getX()>>4,BASE.getZ()>>4)==null)
                throw new AssertionError("fixture chunk vanished before native checks");
            for(var item:level.getEntitiesOfClass(ItemEntity.class,fixtureBox()))initialItems.add(item.getUUID());
            partialChest(0,Items.EMERALD);
            fullChest(2,Items.DIAMOND);
            noContainer(4,Items.GOLD_INGOT);
            vanillaFurnace(6);
            steelFurnace(8);
            brewingStand(10);
            checks.add("partial/full overflow, no container, furnace input/fuel, steel routing, brewing routing");
        }catch(Throwable problem){
            failure=problem;
            problem.printStackTrace();
        }
        finish(server,failure);
    }

    private BlockPos source(int offset){
        BlockPos pos=BASE.offset(0,0,offset);
        BlockPos target=pos.relative(Direction.EAST);
        require(level.getBlockState(pos).isAir()&&level.getBlockState(target).isAir(),
                "fixture endpoint is occupied at "+pos);
        return pos;
    }

    private void chest(BlockPos pos){
        BlockPos target=pos.relative(Direction.EAST);
        level.setBlock(target,Blocks.CHEST.defaultBlockState(),3);placed.add(target);
        require(level.getBlockEntity(target) instanceof ChestBlockEntity,"chest block entity was not created");
    }

    private void partialChest(int offset,net.minecraft.world.item.Item item){
        BlockPos pos=source(offset);chest(pos);
        var target=pos.relative(Direction.EAST);
        var chest=(ChestBlockEntity)level.getBlockEntity(target);
        for(int slot=0;slot<chest.getContainerSize();slot++)chest.setItem(slot,new ItemStack(item,64));
        chest.setItem(0,new ItemStack(item,63));
        Set<UUID> before=nearbyIds(pos);
        MachineInventory.outputFromFace(level,pos,Direction.EAST,new ItemStack(item,3));
        int dropped=countNew(pos,item,before);
        require(chest.getItem(0).getCount()==64&&dropped==2,
                "partial container insertion must store one and drop two: stored="
                        +chest.getItem(0).getCount()+", dropped="+dropped);
        discardNew(pos,before);
        chest.clearContent();
    }

    private void fullChest(int offset,net.minecraft.world.item.Item item){
        BlockPos pos=source(offset);chest(pos);
        var chest=(ChestBlockEntity)level.getBlockEntity(pos.relative(Direction.EAST));
        for(int slot=0;slot<chest.getContainerSize();slot++)chest.setItem(slot,new ItemStack(item,64));
        Set<UUID> before=nearbyIds(pos);
        MachineInventory.outputFromFace(level,pos,Direction.EAST,new ItemStack(item,3));
        int dropped=countNew(pos,item,before);
        require(dropped==3,"full container must drop the complete output stack; dropped="+dropped);
        discardNew(pos,before);
        chest.clearContent();
    }

    private void noContainer(int offset,net.minecraft.world.item.Item item){
        BlockPos pos=source(offset);
        Set<UUID> before=nearbyIds(pos);
        MachineInventory.outputFromFace(level,pos,Direction.EAST,new ItemStack(item,3));
        int dropped=countNew(pos,item,before);
        require(dropped==3,"missing container must drop the complete output stack; dropped="+dropped);
        discardNew(pos,before);
    }

    private void vanillaFurnace(int offset){
        BlockPos pos=source(offset),target=pos.relative(Direction.EAST);
        level.setBlock(target,Blocks.FURNACE.defaultBlockState(),3);placed.add(target);
        require(level.getBlockEntity(target) instanceof AbstractFurnaceBlockEntity,
                "vanilla furnace block entity was not created");
        var furnace=(AbstractFurnaceBlockEntity)level.getBlockEntity(target);
        MachineInventory.outputFromFace(level,pos,Direction.EAST,new ItemStack(Items.RAW_IRON,2));
        MachineInventory.outputFromFace(level,pos,Direction.EAST,new ItemStack(Items.COAL,3));
        require(furnace.getItem(0).is(Items.RAW_IRON)&&furnace.getItem(0).getCount()==2
                        &&furnace.getItem(1).is(Items.COAL)&&furnace.getItem(1).getCount()==3,
                "vanilla furnace must route smeltable input to slot 0 and fuel to slot 1");
        furnace.clearContent();
    }

    private void steelFurnace(int offset){
        BlockPos pos=source(offset),target=pos.relative(Direction.EAST);
        level.setBlock(target,Content.STEEL_FURNACE.defaultBlockState(),3);placed.add(target);
        require(level.getBlockEntity(target) instanceof SteelFurnaceBlockEntity,
                "steel furnace block entity was not created");
        var furnace=(SteelFurnaceBlockEntity)level.getBlockEntity(target);
        MachineInventory.outputFromFace(level,pos,Direction.EAST,new ItemStack(Items.COAL,2));
        MachineInventory.outputFromFace(level,pos,Direction.EAST,new ItemStack(Items.IRON_INGOT));
        require(furnace.getItem(0).is(Items.COAL)&&furnace.getItem(0).getCount()==2
                        &&furnace.getItem(1).is(Items.IRON_INGOT)&&furnace.getItem(1).getCount()==1,
                "steel furnace must route coal and iron to their distinct input slots");
        furnace.clearContent();
    }

    private void brewingStand(int offset){
        BlockPos pos=source(offset),target=pos.relative(Direction.EAST);
        level.setBlock(target,Blocks.BREWING_STAND.defaultBlockState(),3);placed.add(target);
        require(level.getBlockEntity(target) instanceof BrewingStandBlockEntity,
                "brewing stand block entity was not created");
        var stand=(BrewingStandBlockEntity)level.getBlockEntity(target);
        MachineInventory.outputFromFace(level,target.above(),Direction.DOWN,new ItemStack(Items.NETHER_WART,2));
        MachineInventory.outputFromFace(level,pos,Direction.EAST,new ItemStack(Items.BLAZE_POWDER,3));
        require(stand.getItem(3).is(Items.NETHER_WART)&&stand.getItem(3).getCount()==2
                        &&stand.getItem(4).is(Items.BLAZE_POWDER)&&stand.getItem(4).getCount()==3,
                "brewing stand must route ingredient and fuel through the receiving face");
        stand.clearContent();
    }

    private Set<UUID> nearbyIds(BlockPos pos){
        var ids=new HashSet<UUID>();
        for(var item:level.getEntitiesOfClass(ItemEntity.class,box(pos)))ids.add(item.getUUID());
        return ids;
    }
    private int countNew(BlockPos pos,net.minecraft.world.item.Item item,Set<UUID> before){
        int total=0;
        for(var entity:level.getEntitiesOfClass(ItemEntity.class,box(pos)))
            if(!before.contains(entity.getUUID())&&entity.getItem().is(item))total+=entity.getItem().getCount();
        return total;
    }
    private void discardNew(BlockPos pos,Set<UUID> before){
        for(var entity:level.getEntitiesOfClass(ItemEntity.class,box(pos)))
            if(!before.contains(entity.getUUID()))entity.discard();
    }
    private static AABB box(BlockPos pos){return new AABB(pos).inflate(1.5,1.5,1.0);}

    private void cleanup(){
        if(level==null)return;
        for(var item:level.getEntitiesOfClass(ItemEntity.class,fixtureBox()))
            if(!initialItems.contains(item.getUUID()))item.discard();
        for(var pos:placed){
            var container=level.getBlockEntity(pos);
            if(container instanceof Container inventory)inventory.clearContent();
            level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
        }
        placed.clear();
    }
    private static AABB fixtureBox(){return new AABB(BASE.getX()-3,BASE.getY()-2,BASE.getZ()-2,
            BASE.getX()+4,BASE.getY()+4,BASE.getZ()+15);}
    private void require(boolean passed,String message){if(!passed)throw new AssertionError(message);checks.add(message);}

    private void finish(MinecraftServer server,Throwable failure){
        if(done)return;done=true;
        cleanup();
        var report=new LinkedHashMap<String,Object>();
        report.put("status",failure==null?"PASS":"FAIL");report.put("checks",checks);
        report.put("waitedTicks",waitedTicks);
        if(failure!=null)report.put("error",failure.toString());
        try{
            Files.createDirectories(REPORT.toAbsolutePath().getParent());
            Files.writeString(REPORT,new GsonBuilder().setPrettyPrinting().create().toJson(report));
        }catch(Exception outputFailure){outputFailure.printStackTrace();}
        System.out.println("MACHINE_OUTPUT_PROBE "+report);
        if(!Boolean.getBoolean("gv2.probesNoHalt"))server.halt(false);
    }
}
