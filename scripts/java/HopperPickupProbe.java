package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Console-only regression: native pickup, collisions, cooldown and conservation. */
public final class HopperPickupProbe implements ModInitializer {
    private static final BlockPos AIR=new BlockPos(8,200,8),BUSY=new BlockPos(12,200,8),
            LOCKED=new BlockPos(8,200,12),ORDINARY=new BlockPos(12,200,12),
            PARTIAL=new BlockPos(4,200,8),FULL=new BlockPos(4,200,12);
    private static final AABB AREA=new AABB(3,198,7,15,204,14);
    private final LinkedHashMap<BlockPos,BlockState> originals=new LinkedHashMap<>();
    private final ArrayList<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    private Set<UUID> previousItems;
    private ServerLevel level;
    private boolean wasForced,done;
    private int age;
    private ItemEntity above;
    private long spawnedAt;

    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            level=server.overworld();wasForced=level.getForceLoadedChunks().contains(0L);
            level.setChunkForced(0,0,true);level.getChunk(0,0);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done||level==null)return;
            try{
                if(++age==20)setup();
                if(age==40)collisions();
                if(age==41){
                    check(level.getGameTime()==spawnedAt+1&&above.isRemoved()&&count(hopper(AIR),Items.EMERALD)==64,
                            "idle enhanced hopper collects a fresh 64-item entity in the first native world tick");
                    finish(null);
                }
            }catch(Throwable failure){finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("early stop"));});
    }
    private void setup(){
        HopperEnhancerPendingChecks.verify(level,this::check);
        previousItems=level.getEntitiesOfClass(ItemEntity.class,AREA).stream().map(ItemEntity::getUUID).collect(Collectors.toSet());
        for(var pos:List.of(AIR,BUSY,LOCKED,ORDINARY,PARTIAL,FULL)){
            put(pos,Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING,Direction.EAST)
                    .setValue(HopperBlock.ENABLED,!pos.equals(LOCKED)));
            if(!pos.equals(ORDINARY))HopperEnhancers.install(hopper(pos));
        }
        put(BUSY.east(),Blocks.BARREL.defaultBlockState());put(ORDINARY.east(),Blocks.BARREL.defaultBlockState());
        put(LOCKED.above(),Blocks.REDSTONE_BLOCK.defaultBlockState());
    }
    private void collisions(){
        above=item(AIR,1.1);
        spawnedAt=level.getGameTime();
        for(var pos:List.of(BUSY,ORDINARY)){
            var h=hopper(pos);h.setItem(0,new ItemStack(Items.DIRT,64));
            HopperBlockEntity.pushItemsTick(level,pos,level.getBlockState(pos),h);
            var loose=item(pos,.75);
            HopperBlockEntity.entityInside(level,pos,level.getBlockState(pos),loose,h);
            if(pos.equals(BUSY)){
                check(loose.isRemoved()&&count(h,Items.EMERALD)==64,
                        "collision collects the whole stack immediately after this tick's output transfer");
                HopperBlockEntity.entityInside(level,pos,level.getBlockState(pos),loose,h);
                check(count(h,Items.EMERALD)==64,"repeated collision with a collected entity cannot duplicate its stack");
                check(count((net.minecraft.world.Container)level.getBlockEntity(pos.east()),Items.EMERALD)==0,
                        "pickup does not perform an extra output transfer");
            }else check(!loose.isRemoved()&&loose.getItem().getCount()==64&&count(h,Items.EMERALD)==0,
                    "ordinary hopper retains its native cooldown");
        }
        var blocked=item(LOCKED,.75);
        HopperBlockEntity.entityInside(level,LOCKED,level.getBlockState(LOCKED),blocked,hopper(LOCKED));
        check(!blocked.isRemoved()&&hopper(LOCKED).isEmpty(),"redstone-disabled enhanced hopper does not collect");
        level.setBlock(LOCKED.above(),Blocks.AIR.defaultBlockState(),3);
        HopperBlockEntity.entityInside(level,LOCKED,level.getBlockState(LOCKED),blocked,hopper(LOCKED));
        check(blocked.isRemoved()&&count(hopper(LOCKED),Items.EMERALD)==64,
                "removing redstone lock permits immediate whole-stack intake");
        var partial=hopper(PARTIAL);
        for(int i=0;i<5;i++)partial.setItem(i,new ItemStack(i==4?Items.EMERALD:Items.DIRT,i==4?60:64));
        var remaining=item(PARTIAL,.75);
        HopperBlockEntity.entityInside(level,PARTIAL,level.getBlockState(PARTIAL),remaining,partial);
        check(count(partial,Items.EMERALD)==64&&!remaining.isRemoved()&&remaining.getItem().getCount()==60,
                "partial pickup preserves the exact remainder without duplicates");
        partial.setItem(4,new ItemStack(Items.EMERALD,60));
        var named=item(PARTIAL,.75);
        named.getItem().set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("hopper fixture"));
        HopperBlockEntity.entityInside(level,PARTIAL,level.getBlockState(PARTIAL),named,partial);
        check(!named.isRemoved()&&named.getItem().getCount()==64&&count(partial,Items.EMERALD)==60,
                "incompatible item components are never merged");
        var full=hopper(FULL);for(int i=0;i<5;i++)full.setItem(i,new ItemStack(Items.DIRT,64));
        var rejected=item(FULL,.75);
        HopperBlockEntity.entityInside(level,FULL,level.getBlockState(FULL),rejected,full);
        check(!rejected.isRemoved()&&rejected.getItem().getCount()==64&&count(full,Items.DIRT)==320,
                "full hopper leaves the item entity intact");
    }
    private ItemEntity item(BlockPos pos,double y){
        var item=new ItemEntity(level,pos.getX()+.5,pos.getY()+y,pos.getZ()+.5,new ItemStack(Items.EMERALD,64));
        item.setNoGravity(true);item.setDeltaMovement(Vec3.ZERO);item.setPickUpDelay(40);
        level.addFreshEntity(item);return item;
    }
    private HopperBlockEntity hopper(BlockPos pos){return (HopperBlockEntity)level.getBlockEntity(pos);}
    private static int count(net.minecraft.world.Container c,net.minecraft.world.item.Item item){
        int n=0;for(int i=0;i<c.getContainerSize();i++)if(c.getItem(i).is(item))n+=c.getItem(i).getCount();return n;
    }
    private void put(BlockPos pos,BlockState state){
        var old=level.getBlockState(pos);
        if(!old.isAir()||level.getBlockEntity(pos)!=null)throw new AssertionError("occupied fixture: "+pos);
        originals.put(pos,old);level.setBlock(pos,state,3);
    }
    private void check(boolean passed,String label){if(passed)checks.add(label);else failures.add(label);}
    private void finish(Throwable failure){
        if(done)return;done=true;
        if(failure!=null)failures.add(failure.toString());
        try{
            for(var entry:originals.entrySet()){
                if(level.getBlockEntity(entry.getKey()) instanceof net.minecraft.world.Container c)c.clearContent();
                level.setBlock(entry.getKey(),entry.getValue(),3);
            }
            if(previousItems!=null)for(var item:level.getEntitiesOfClass(ItemEntity.class,AREA))
                if(!previousItems.contains(item.getUUID()))item.discard();
            if(level!=null&&!wasForced)level.setChunkForced(0,0,false);
            var report=new LinkedHashMap<String,Object>();report.put("status",failures.isEmpty()?"PASS":"FAIL");
            report.put("checks",checks);report.put("failures",failures);
            Files.writeString(Path.of(System.getProperty("gv2.hopperResult",System.getProperty("gv2.edgeReport"))),new Gson().toJson(report));
        }catch(Exception e){e.printStackTrace();}
    }
}
