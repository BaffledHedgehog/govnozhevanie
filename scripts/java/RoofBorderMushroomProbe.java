package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Console-only controlled-visibility regression at the Nether roof chunk border. */
public final class RoofBorderMushroomProbe implements ModInitializer {
    public static volatile ServerLevel MASK_LEVEL;
    public static volatile int MASK_X, MASK_Z;
    public static volatile boolean MASK_ENABLED;
    public static final AtomicInteger HIDDEN_GET_NOW=new AtomicInteger();
    public static final AtomicInteger HIDDEN_GET_CHUNK=new AtomicInteger();
    public static final AtomicInteger HIDDEN_CREATE_REQUEST=new AtomicInteger();
    public static final List<String> HIDDEN_GET_CHUNK_STACKS=Collections.synchronizedList(new ArrayList<>());
    public static void recordHiddenGetChunk(boolean create){
        HIDDEN_GET_CHUNK.incrementAndGet();
        if(create){HIDDEN_CREATE_REQUEST.incrementAndGet();return;}
        if(HIDDEN_GET_CHUNK_STACKS.size()<2)HIDDEN_GET_CHUNK_STACKS.add(StackWalker.getInstance().walk(frames->frames
                .filter(frame->!frame.getClassName().startsWith("dev.govnoshevanie2.roofborder.mixin.")
                        &&!frame.getClassName().startsWith("net.minecraft.server.level.ServerChunkCache")
                        &&!frame.getClassName().equals(RoofBorderMushroomProbe.class.getName()))
                .limit(8).map(frame->frame.getClassName()+"#"+frame.getMethodName())
                .collect(java.util.stream.Collectors.joining(" <- "))));
    }

    private static final int X=-305, EAST_X=-304, Z=10960, CHUNK_X=-20, EAST_CHUNK_X=-19, CHUNK_Z=685;
    private static final AABB ITEM_AREA=new AABB(-312,124,10952,-296,136,10976);
    private final Path report=Path.of(System.getProperty("gv2.edgeReport"));
    private final List<String> checks=new ArrayList<>();
    private final List<String> diagnostics=new ArrayList<>();
    private final Map<BlockPos,BlockState> savedStates=new LinkedHashMap<>();
    private final Map<BlockPos,CompoundTag> savedEntities=new LinkedHashMap<>();
    private final Set<UUID> preexistingItems=new HashSet<>();
    private final Set<UUID> ownedDrops=new HashSet<>();
    private MinecraftServer server; private ServerLevel nether; private LevelChunk sourceChunk,eastChunk;
    private BlockPos brown,red,chestPos; private boolean sourceForced,eastForced,forceStateCaptured,done;

    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;try{setupAndRun();finish(null);}catch(Throwable failure){failure.printStackTrace();finish(failure);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done)finish(new AssertionError("roof border fixture stopped early"));});
    }
    private void setupAndRun(){
        nether=server.getLevel(Level.NETHER);require(nether!=null,"Nether level exists");
        require(X>>4==CHUNK_X&&EAST_X>>4==EAST_CHUNK_X&&Z>>4==CHUNK_Z,"fixture uses reported source and east-neighbor chunk coordinates");
        long sourceKey=net.minecraft.world.level.ChunkPos.pack(CHUNK_X,CHUNK_Z),eastKey=net.minecraft.world.level.ChunkPos.pack(EAST_CHUNK_X,CHUNK_Z);
        sourceForced=nether.getForceLoadedChunks().contains(sourceKey);eastForced=nether.getForceLoadedChunks().contains(eastKey);forceStateCaptured=true;
        if(!sourceForced)nether.setChunkForced(CHUNK_X,CHUNK_Z,true);if(!eastForced)nether.setChunkForced(EAST_CHUNK_X,CHUNK_Z,true);
        sourceChunk=nether.getChunk(CHUNK_X,CHUNK_Z);eastChunk=nether.getChunk(EAST_CHUNK_X,CHUNK_Z);
        require(nether.getChunkSource().getChunkNow(CHUNK_X,CHUNK_Z)==sourceChunk
                        &&nether.getChunkSource().getChunkNow(EAST_CHUNK_X,CHUNK_Z)==eastChunk,
                "both border chunks are fully loaded before applying the visibility mask");

        brown=new BlockPos(X,128,Z);red=new BlockPos(X,128,Z+1);chestPos=new BlockPos(X,128,Z+2);
        snapshotColumn(brown);
        require(!hasSavedEntity(brown),"reported brown-mushroom column contains no pre-existing block entity");
        int redZ=findPlainColumn(Z+1);require(redZ>=0,"bounded source chunk has a clear red-mushroom fixture column");
        red=new BlockPos(X,128,redZ);
        int chestZ=findPlainColumn(red.getZ()+1);require(chestZ>=0,"bounded source chunk has a clear chest fixture column");
        chestPos=new BlockPos(X,128,chestZ);
        // Refresh snapshots for the bounded columns selected above.
        snapshotColumn(red);snapshotColumn(chestPos);
        require(!savedEntities.containsKey(brown)&&!savedEntities.containsKey(red)&&!savedEntities.containsKey(chestPos),
                "mushroom and chest fixture cells have no pre-existing block entities");
        for(var item:nether.getEntitiesOfClass(ItemEntity.class,ITEM_AREA))preexistingItems.add(item.getUUID());
        prepareMushroom(brown,Blocks.BROWN_MUSHROOM);prepareMushroom(red,Blocks.RED_MUSHROOM);prepareChest(chestPos);
        HIDDEN_GET_NOW.set(0);HIDDEN_GET_CHUNK.set(0);HIDDEN_CREATE_REQUEST.set(0);
        HIDDEN_GET_CHUNK_STACKS.clear();MASK_LEVEL=nether;MASK_X=EAST_CHUNK_X;MASK_Z=CHUNK_Z;MASK_ENABLED=true;
        boolean brownRaised,redRaised,chestRaised,redLowered,brownLowered;int redLookups,brownLookups,chestLookups;
        BlockState redSourceBefore,redTargetBefore,brownSourceBefore,brownTargetBefore,redSupportBefore,brownSupportBefore;
        boolean redSourceCanSurvive,redTargetCanSurvive,brownSourceCanSurvive,brownTargetCanSurvive;
        int redSourceLight,brownSourceLight;boolean redSupportLightExempt,brownSupportLightExempt;
        BlockState redSourceAfterRaise,redTargetAfterRaise,brownSourceAfterRaise,brownTargetAfterRaise;
        boolean redTargetCanSurviveAfterRaise,brownTargetCanSurviveAfterRaise;
        try{
            redSourceBefore=nether.getBlockState(red);redTargetBefore=nether.getBlockState(red.above());redSupportBefore=nether.getBlockState(red.below());
            brownSourceBefore=nether.getBlockState(brown);brownTargetBefore=nether.getBlockState(brown.above());brownSupportBefore=nether.getBlockState(brown.below());
            redSourceCanSurvive=redSourceBefore.canSurvive(nether,red);redTargetCanSurvive=redSourceBefore.canSurvive(nether,red.above());
            brownSourceCanSurvive=brownSourceBefore.canSurvive(nether,brown);brownTargetCanSurvive=brownSourceBefore.canSurvive(nether,brown.above());
            redSourceLight=nether.getRawBrightness(red,0);brownSourceLight=nether.getRawBrightness(brown,0);
            redSupportLightExempt=redSupportBefore.is(BlockTags.OVERRIDES_MUSHROOM_LIGHT_REQUIREMENT);
            brownSupportLightExempt=brownSupportBefore.is(BlockTags.OVERRIDES_MUSHROOM_LIGHT_REQUIREMENT);
            int before=HIDDEN_GET_NOW.get();redRaised=NetherRoofDisplacement.raise(nether,sourceChunk,red.getX(),red.getZ(),127,128);redLookups=HIDDEN_GET_NOW.get()-before;
            redSourceAfterRaise=nether.getBlockState(red);redTargetAfterRaise=nether.getBlockState(red.above());
            redTargetCanSurviveAfterRaise=redTargetAfterRaise.canSurvive(nether,red.above());
            before=HIDDEN_GET_NOW.get();brownRaised=NetherRoofDisplacement.raise(nether,sourceChunk,brown.getX(),brown.getZ(),127,128);brownLookups=HIDDEN_GET_NOW.get()-before;
            brownSourceAfterRaise=nether.getBlockState(brown);brownTargetAfterRaise=nether.getBlockState(brown.above());
            brownTargetCanSurviveAfterRaise=brownTargetAfterRaise.canSurvive(nether,brown.above());
            before=HIDDEN_GET_NOW.get();chestRaised=NetherRoofDisplacement.raise(nether,sourceChunk,chestPos.getX(),chestPos.getZ(),127,128);chestLookups=HIDDEN_GET_NOW.get()-before;
            redLowered=NetherRoofDisplacement.lower(nether,sourceChunk,red.getX(),red.getZ(),128,127);
            brownLowered=NetherRoofDisplacement.lower(nether,sourceChunk,brown.getX(),brown.getZ(),128,127);
        }finally{MASK_ENABLED=false;MASK_LEVEL=null;}
        int maskedLookups=HIDDEN_GET_NOW.get(),getChunkCalls=HIDDEN_GET_CHUNK.get(),createRequests=HIDDEN_CREATE_REQUEST.get();
        diagnostics.add("red before: source="+redSourceBefore+" target="+redTargetBefore+" support="+redSupportBefore+" light="+redSourceLight+" supportLightExempt="+redSupportLightExempt+" sourceCanSurvive="+redSourceCanSurvive+" targetCanSurvive="+redTargetCanSurvive);
        diagnostics.add("red after raise="+redRaised+": source="+redSourceAfterRaise+" target="+redTargetAfterRaise+" targetCanSurvive="+redTargetCanSurviveAfterRaise+"; down="+redLowered);
        diagnostics.add("brown before: source="+brownSourceBefore+" target="+brownTargetBefore+" support="+brownSupportBefore+" light="+brownSourceLight+" supportLightExempt="+brownSupportLightExempt+" sourceCanSurvive="+brownSourceCanSurvive+" targetCanSurvive="+brownTargetCanSurvive);
        diagnostics.add("brown after raise="+brownRaised+": source="+brownSourceAfterRaise+" target="+brownTargetAfterRaise+" targetCanSurvive="+brownTargetCanSurviveAfterRaise+"; down="+brownLowered);
        diagnostics.add("chest raise="+chestRaised+": state="+nether.getBlockState(chestPos)+" BE="+nether.getBlockEntity(chestPos));
        require(redLookups>0&&brownLookups>0&&chestLookups>0,
                "production loaded checks encountered the hidden east neighbor for both mushrooms and chest");
        require(redRaised&&redTargetAfterRaise.is(Blocks.RED_MUSHROOM)
                        &&redSourceAfterRaise.is(Blocks.BEDROCK),
                "red mushroom at the border moves up exactly one block");
        require(brownRaised&&brownTargetAfterRaise.is(Blocks.BROWN_MUSHROOM)
                        &&brownSourceAfterRaise.is(Blocks.BEDROCK),
                "brown mushroom at (-305,128,10960) moves up exactly one block");
        require(redLowered&&nether.getBlockState(red).is(Blocks.RED_MUSHROOM)&&nether.getBlockState(red.above()).isAir()
                        &&brownLowered&&nether.getBlockState(brown).is(Blocks.BROWN_MUSHROOM)&&nether.getBlockState(brown.above()).isAir(),
                "masked lower wave returns both mushrooms one block without drops");
        require(!chestRaised&&nether.getBlockState(chestPos).is(Blocks.CHEST)
                        &&nether.getBlockEntity(chestPos) instanceof ChestBlockEntity chest
                        &&((Container)chest).countItem(Items.DIAMOND)==17,
                "inventory chest at the same hidden border still vetoes movement and preserves contents");
        require(newMushroomDrops().isEmpty(),"mushroom movement creates no item drops");
        require(nether.getChunkSource().getChunkNow(CHUNK_X,CHUNK_Z)==sourceChunk
                        &&nether.getChunkSource().getChunkNow(EAST_CHUNK_X,CHUNK_Z)==eastChunk,
                "masked movement leaves both already-loaded chunk objects intact");
        require(nether.getForceLoadedChunks().contains(sourceKey)&&nether.getForceLoadedChunks().contains(eastKey),
                "both chunks remain force-loaded throughout the bounded transaction");
        require(createRequests==0,"movement made no getChunk(..., true) chunk creation request for the masked neighbor");
        checks.add("masked neighbor observations: getChunkNow="+maskedLookups+", getChunk(..., false) read-only calls="+getChunkCalls);
        checks.add("read-only getChunk calls returned unavailable; create=true requests="+createRequests);
        checks.addAll(HIDDEN_GET_CHUNK_STACKS.stream().map(stack->"read-only getChunk caller: "+stack).toList());
    }
    private int findPlainColumn(int startZ){
        for(int z=startZ;z<(CHUNK_Z+1)*16;z++)if(plainColumn(X,z))return z;
        return -1;
    }
    private boolean plainColumn(int x,int z){
        for(int y=126;y<nether.getMaxY();y++)if(nether.getBlockEntity(new BlockPos(x,y,z))!=null)return false;
        return true;
    }
    private void snapshotColumn(BlockPos center){
        for(int y=126;y<nether.getMaxY();y++)snapshot(new BlockPos(center.getX(),y,center.getZ()));
    }
    private boolean hasSavedEntity(BlockPos center){
        return savedEntities.keySet().stream().anyMatch(pos->pos.getX()==center.getX()&&pos.getZ()==center.getZ());
    }
    private void snapshot(BlockPos pos){
        BlockPos key=pos.immutable();if(savedStates.containsKey(key))return;
        savedStates.put(key,nether.getBlockState(key));BlockEntity entity=nether.getBlockEntity(key);
        if(entity!=null)savedEntities.put(key,entity.saveWithFullMetadata(nether.registryAccess()).copy());
    }
    private void prepareMushroom(BlockPos pos,Block mushroom){
        set(pos.below(),Blocks.BEDROCK.defaultBlockState());set(pos,mushroom.defaultBlockState());clearAbove(pos);
    }
    private void prepareChest(BlockPos pos){
        set(pos.below(),Blocks.BEDROCK.defaultBlockState());set(pos,Blocks.CHEST.defaultBlockState());clearAbove(pos);
        BlockEntity blockEntity=nether.getBlockEntity(pos);require(blockEntity instanceof ChestBlockEntity,"native chest block entity created at hidden border");
        ((Container)blockEntity).setItem(0,new ItemStack(Items.DIAMOND,17));
    }
    private void clearAbove(BlockPos pos){for(int y=pos.getY()+1;y<nether.getMaxY();y++)set(new BlockPos(pos.getX(),y,pos.getZ()),Blocks.AIR.defaultBlockState());}
    private void set(BlockPos pos,BlockState state){nether.setBlock(pos,state,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);}
    private List<ItemEntity> newMushroomDrops(){
        var result=nether.getEntitiesOfClass(ItemEntity.class,ITEM_AREA).stream()
                .filter(item->!preexistingItems.contains(item.getUUID())
                        &&(item.getItem().is(Items.RED_MUSHROOM)||item.getItem().is(Items.BROWN_MUSHROOM))).toList();
        result.forEach(item->ownedDrops.add(item.getUUID()));return result;
    }
    private void require(boolean passed,String description){if(!passed)throw new AssertionError(description);checks.add(description);}
    private void finish(Throwable failure){
        if(done)return;done=true;MASK_ENABLED=false;MASK_LEVEL=null;Throwable result=failure;
        try{
            if(nether!=null){
                BlockEntity fixture=chestPos==null?null:nether.getBlockEntity(chestPos);if(fixture instanceof Container container)container.clearContent();
                for(var entry:savedStates.entrySet())nether.setBlock(entry.getKey(),entry.getValue(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
                for(var entry:savedEntities.entrySet()){
                    var state=savedStates.get(entry.getKey());BlockEntity restored=BlockEntity.loadStatic(entry.getKey(),state,entry.getValue(),nether.registryAccess());
                    if(restored!=null){restored.setLevel(nether);nether.setBlockEntity(restored);}
                }
                for(var item:nether.getEntitiesOfClass(ItemEntity.class,ITEM_AREA))if(ownedDrops.contains(item.getUUID()))item.discard();
                if(forceStateCaptured){
                    if(!sourceForced)nether.setChunkForced(CHUNK_X,CHUNK_Z,false);
                    if(!eastForced)nether.setChunkForced(EAST_CHUNK_X,CHUNK_Z,false);
                }
            }
        }catch(Throwable cleanup){if(result==null)result=cleanup;else result.addSuppressed(cleanup);cleanup.printStackTrace();}
        var json=new LinkedHashMap<String,Object>();json.put("status",result==null?"PASS":"FAIL");json.put("checks",checks);
        json.put("hidden_get_chunk_now_calls",HIDDEN_GET_NOW.get());json.put("hidden_get_chunk_calls",HIDDEN_GET_CHUNK.get());
        json.put("hidden_create_requests",HIDDEN_CREATE_REQUEST.get());json.put("readonly_get_chunk_callers",List.copyOf(HIDDEN_GET_CHUNK_STACKS));
        json.put("diagnostics",List.copyOf(diagnostics));
        if(result!=null)json.put("error",result.toString());
        try{Files.writeString(report,new GsonBuilder().setPrettyPrinting().create().toJson(json));
            System.out.println("GV2_ROOF_BORDER_MUSHROOM "+new GsonBuilder().create().toJson(json));}
        catch(Throwable outputFailure){outputFailure.printStackTrace();}
    }
}
