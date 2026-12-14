package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Focused sorter routing and native filter-frame lifecycle probe. */
public final class ConveyorSorterProbe implements ModInitializer {
    private static final BlockPos NODE=new BlockPos(40,290,8);
    private final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();
    private final List<ItemEntity> owned=new ArrayList<>();
    private final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    private net.minecraft.server.level.ServerLevel level;
    private boolean forced,done;
    private int age;
    private ItemEntity verticalItem;

    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            level=server.overworld();forced=level.getForceLoadedChunks().contains(ChunkPos.pack(2,0));
            if(!forced)level.setChunkForced(2,0,true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done||level==null||level.getChunkSource().getChunkNow(2,0)==null
                    ||!level.areEntitiesLoaded(ChunkPos.pack(2,0))
                    ||!level.areEntitiesActuallyLoadedAndTicking(new ChunkPos(2,0)))return;
            try{
                if(age++==0)horizontalAndFrameChecks();
                else if(age==2)verticalCheck();
                else if(age==3)verticalSideCheck();
                else if(age>=4)finish(null);
            }catch(Throwable failure){finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped before sorter probe completed"));});
    }

    private void horizontalAndFrameChecks(){
        checkRecipesAndPersistence();
        for(int x=38;x<=42;x++)for(int z=6;z<=10;z++)for(int y=288;y<=293;y++){
            BlockPos pos=new BlockPos(x,y,z);
            if(!level.getBlockState(pos).isAir()||level.getBlockEntity(pos)!=null)
                throw new AssertionError("occupied sorter fixture cell: "+pos);
        }
        BlockPos source=NODE.west();
        set(NODE,Content.CONVEYOR_SORTER.defaultBlockState());
        set(source,belt(Direction.EAST));set(NODE.north(),belt(Direction.SOUTH));set(NODE.south(),belt(Direction.NORTH));
        ItemFrame frame=filterFrame();
        check(frame!=null,"placing a sorter creates its tagged top item frame");
        if(frame==null)return;
        ItemStack filter=named(Items.IRON_ORE,"Filter name");frame.setItem(filter,false);
        runHorizontal(named(Items.IRON_ORE,"Different name"),Direction.EAST,
                "normal sorter matches registry ID and ignores item components");
        runHorizontal(new ItemStack(Items.COAL),Direction.SOUTH,"normal mismatch takes first accepted side");
        runHorizontal(new ItemStack(Items.COPPER_INGOT),Direction.NORTH,"normal side exits alternate");

        set(NODE,Content.INVERTED_CONVEYOR_SORTER.defaultBlockState());
        frame=filterFrame();
        runHorizontal(named(Items.IRON_ORE,"Another name"),Direction.SOUTH,"inverted match takes side route");
        runHorizontal(new ItemStack(Items.COAL),Direction.EAST,"inverted mismatch travels straight");
        frame.setItem(ItemStack.EMPTY,false);
        runHorizontal(new ItemStack(Items.COPPER_INGOT),Direction.EAST,"empty inverted filter matches no item IDs");

        set(NODE,Content.CONVEYOR_SORTER.defaultBlockState());
        frame=filterFrame();frame.setItem(new ItemStack(Items.IRON_ORE),false);
        set(NODE.north(),Blocks.AIR.defaultBlockState());
        runHorizontal(new ItemStack(Items.COAL),Direction.SOUTH,"accepted conveyor outranks air");
        set(NODE.south(),Blocks.CHEST.defaultBlockState());
        runHorizontal(new ItemStack(Items.COAL),Direction.SOUTH,"container exit outranks air");
        var chest=MachineInventory.containerAt(level,NODE.south());
        check(chest!=null&&chest.getItem(0).is(Items.COAL)&&chest.getItem(0).getCount()==1,
                "sorter inserts the diverted item into the native container without loss");
        if(chest!=null)chest.clearContent();
        set(NODE.south(),Blocks.AIR.defaultBlockState());
        Conveyors.forgetRouter(level.getChunkSource().getChunkNow(NODE.getX()>>4,NODE.getZ()>>4),NODE);
        runHorizontal(new ItemStack(Items.COAL),Direction.SOUTH,"two air exits alternate from first side");
        runHorizontal(new ItemStack(Items.COAL),Direction.NORTH,"two air exits alternate sides");
        set(NODE.south(),Blocks.STONE.defaultBlockState());
        runHorizontal(new ItemStack(Items.COAL),Direction.NORTH,"air exit wins over solid side");
        set(NODE.south(),Blocks.AIR.defaultBlockState());
        frame.setItem(new ItemStack(Items.IRON_ORE),false);

        frame.hurtServer(level,level.damageSources().generic(),100.0F);
        frame.hurtServer(level,level.damageSources().generic(),100.0F);
        check(filterFrame()!=null,"breaking managed frame restores an editable empty frame");
        check(frame.isRemoved()&&filterFrame()!=null&&filterFrame()!=frame,
                "empty native frame is actually removed and replaced");
        check(countNearby(Items.IRON_ORE)==1,"breaking managed frame conserves its filter item");
        check(countNearby(Items.ITEM_FRAME)==0,"managed filter frame does not drop a free item frame");

        ItemFrame restored=filterFrame();restored.setItem(new ItemStack(Items.DIAMOND),false);
        level.setBlock(NODE,Blocks.AIR.defaultBlockState(),3);
        check(filterFrame()==null,"breaking sorter removes its attached frame");
        check(countNearby(Items.DIAMOND)==1,"breaking sorter drops its displayed filter exactly once");
        check(countNearby(Items.ITEM_FRAME)==0,"breaking sorter never drops a free item frame");

        set(NODE,Content.CONVEYOR_SORTER.defaultBlockState());
        set(NODE.below(),belt(Direction.UP));
        ItemFrame verticalFilter=filterFrame();verticalFilter.setItem(new ItemStack(Items.IRON_ORE),false);
        verticalItem=spawn(NODE.below().getX()+.5,NODE.below().getY()+.05,NODE.getZ()+.5,
                new ItemStack(Items.IRON_ORE));
        Conveyors.work(level,NODE.below(),level.getBlockState(NODE.below()));
    }

    private void verticalCheck(){
        if(verticalItem==null)return;
        verticalItem.teleportTo(NODE.getX()+.5,NODE.getY()+.4,NODE.getZ()+.5);
        Conveyors.work(level,NODE,level.getBlockState(NODE));
        check(Conveyors.flowDirection(verticalItem)==Direction.UP,"sorter preserves vertical straight output");
        verticalItem.discard();
        verticalItem=spawn(NODE.below().getX()+.5,NODE.below().getY()+.05,NODE.getZ()+.5,
                new ItemStack(Items.COAL));
        Conveyors.work(level,NODE.below(),level.getBlockState(NODE.below()));
    }
    private void verticalSideCheck(){
        verticalItem.teleportTo(NODE.getX()+.5,NODE.getY()+.4,NODE.getZ()+.5);
        Conveyors.work(level,NODE,level.getBlockState(NODE));
        check(Conveyors.flowDirection(verticalItem)==Direction.WEST,
                "vertical mismatch diverts to the connected horizontal conveyor");
        finish(null);
    }

    private void checkRecipesAndPersistence(){
        var input=net.minecraft.world.item.crafting.CraftingInput.of(1,2,List.of(
                new ItemStack(Items.ITEM_FRAME),new ItemStack(Content.MECHANICAL_CONVEYOR_ITEM)));
        var normal=recipe("conveyor_sorter");
        check(normal.matches(input,level)&&normal.assemble(input).is(Content.CONVEYOR_SORTER_ITEM),
                "native sorter recipe places the frame above the conveyor");
        var reversed=net.minecraft.world.item.crafting.CraftingInput.of(1,2,List.of(
                new ItemStack(Content.MECHANICAL_CONVEYOR_ITEM),new ItemStack(Items.ITEM_FRAME)));
        check(!normal.matches(reversed,level),"sorter recipe rejects reversed vertical order");
        for(boolean invert:new boolean[]{true,false}){
            var conversion=recipe(invert?"inverted_conveyor_sorter":"conveyor_sorter_from_inverted");
            var source=invert?Content.CONVEYOR_SORTER_ITEM:Content.INVERTED_CONVEYOR_SORTER_ITEM;
            var output=invert?Content.INVERTED_CONVEYOR_SORTER_ITEM:Content.CONVEYOR_SORTER_ITEM;
            var single=net.minecraft.world.item.crafting.CraftingInput.of(1,1,List.of(new ItemStack(source)));
            check(conversion.matches(single,level)&&conversion.assemble(single).is(output)
                    &&conversion.assemble(single).getCount()==1,"native reversible sorter conversion invert="+invert);
        }
        var slow=new ItemFrame(net.minecraft.world.entity.EntityTypes.ITEM_FRAME,level);
        UnloadingFrames.mark(slow,true);slow.setItem(named(Items.DIRT,"Persistent slow filter"),false);
        var saved=net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());
        slow.saveWithoutId(saved);
        var restored=new ItemFrame(net.minecraft.world.entity.EntityTypes.ITEM_FRAME,level);
        restored.load(net.minecraft.world.level.storage.TagValueInput.create(
                net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),saved.buildResult()));
        check(UnloadingFrames.isUnloading(restored)&&UnloadingFrames.isSlow(restored)
                &&ItemStack.isSameItemSameComponents(slow.getItem(),restored.getItem()),
                "slow frame native NBT roundtrip preserves mode and filter");
        restored.setItem(ItemStack.EMPTY,false);
        check(restored.getPickResult().is(Content.SLOW_UNLOADING_FRAME),"restored slow frame keeps its item variant");
    }
    private net.minecraft.world.item.crafting.CraftingRecipe recipe(String name){
        return (net.minecraft.world.item.crafting.CraftingRecipe)level.recipeAccess().byKey(
                net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE,
                        Govnoshevanie2.id(name))).orElseThrow().value();
    }

    private void runHorizontal(ItemStack stack,Direction expected,String message){
        ItemEntity item=spawn(NODE.west().getX()+.9,NODE.getY()+1.01,NODE.getZ()+.5,stack);
        Conveyors.work(level,NODE.west(),level.getBlockState(NODE.west()));
        check(Conveyors.flowDirection(item)==expected,message+" (actual="+Conveyors.flowDirection(item)+")");
        item.discard();
    }

    private ItemFrame filterFrame(){
        return level.getEntitiesOfClass(ItemFrame.class,new AABB(NODE.above()),
                frame->frame.entityTags().contains(ConveyorSorterBlock.FRAME_TAG)&&!frame.isRemoved()).stream().findFirst().orElse(null);
    }
    private int countNearby(net.minecraft.world.item.Item item){
        return level.getEntitiesOfClass(ItemEntity.class,new AABB(NODE).inflate(4),e->e.getItem().is(item))
                .stream().mapToInt(e->e.getItem().getCount()).sum();
    }
    private ItemStack named(net.minecraft.world.item.Item item,String name){
        ItemStack stack=new ItemStack(item);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal(name));
        return stack;
    }
    private BlockState belt(Direction direction){return Content.MECHANICAL_CONVEYOR.defaultBlockState()
            .setValue(BlockStateProperties.FACING,direction);}
    private ItemEntity spawn(double x,double y,double z,ItemStack stack){
        ItemEntity entity=new ItemEntity(level,x,y,z,stack);entity.setNoGravity(true);entity.setDeltaMovement(Vec3.ZERO);
        if(!level.addFreshEntity(entity))throw new AssertionError("sorter probe item add failed");
        owned.add(entity);return entity;
    }
    private void set(BlockPos pos,BlockState state){
        if(!saved.containsKey(pos)){
            if(!level.getBlockState(pos).isAir()||level.getBlockEntity(pos)!=null)
                throw new AssertionError("sorter fixture cell not clear: "+pos);
            saved.put(pos,level.getBlockState(pos));
        }
        level.setBlock(pos,state,3);
    }
    private void check(boolean valid,String message){(valid?checks:failures).add(message);}
    private void finish(Throwable failure){
        if(done)return;done=true;if(failure!=null)failures.add(failure.toString());
        if(level!=null){
            saved.forEach((pos,state)->level.setBlock(pos,state,3));
            level.getEntitiesOfClass(ItemFrame.class,new AABB(NODE).inflate(2),e->e.entityTags().contains(ConveyorSorterBlock.FRAME_TAG))
                    .forEach(ItemFrame::discard);
            level.getEntitiesOfClass(ItemEntity.class,new AABB(NODE).inflate(4),e->true).forEach(ItemEntity::discard);
            if(!forced)level.setChunkForced(2,0,false);
        }
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting()
                .create().toJson(Map.of("status",failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures))+"\n");}
        catch(Exception error){throw new RuntimeException(error);}
    }
}
