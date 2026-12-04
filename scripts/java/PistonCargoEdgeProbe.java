package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Console-only hopper-I/O regression while native pistons carry filled containers. */
public final class PistonCargoEdgeProbe implements ModInitializer {
    private static final int X0=8, X1=14, Z=8, Y=290;
    private static final BlockPos PISTON=new BlockPos(9,Y,Z), SOURCE=new BlockPos(10,Y,Z), DEST=new BlockPos(11,Y,Z);
    private static final BlockPos POWER=PISTON.below(), FEEDER=SOURCE.above(), OUTPUT=DEST.below();
    private static final Path RESULT=Path.of(System.getProperty("gv2.edgeReport","../.tools/piston-cargo-edge-result.json"));
    private static final List<Block> CASES=List.of(Blocks.BARREL,Blocks.SHULKER_BOX);

    @Override public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(s->new Session(s).start());}

    private static final class Session {
        final MinecraftServer server; final ServerLevel level;
        final Map<BlockPos,BlockState> original=new LinkedHashMap<>();
        final Set<UUID> foreign=new HashSet<>(),owned=new HashSet<>();
        final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
        int index=-1,age; boolean movingSeen,wasForced,done,pulling,fixtureOwned;
        Session(MinecraftServer server){this.server=server;level=server.overworld();}

        void start(){
            long key=new ChunkPos(0,0).pack();wasForced=level.getForceLoadedChunks().contains(key);
            if(!wasForced)level.setChunkForced(0,0,true);
            ServerTickEvents.END_SERVER_TICK.register(s->{if(s==server&&!done)tick();});
            ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(s==server&&!done){fail("server stopped before probe completion");finish();}});
            System.out.println("GV2_PISTON_EDGE_PROBE waiting for fixture chunk");
        }

        void tick(){try{
            if(level.getChunkSource().getChunkNow(0,0)==null)return;
            if(original.isEmpty()){prepare();return;}
            if(index<0){startCase(0);return;}
            if(index>=CASES.size()){finish();return;}
            age++;
            if(age==10&&!pulling){
                require(((Container)level.getBlockEntity(SOURCE)).countItem(Items.GOLD_INGOT)>0,"native feeder transfers gold before moving its destination");
                level.setBlock(POWER,Blocks.REDSTONE_BLOCK.defaultBlockState(),2);
                require(level.getBlockState(PISTON).triggerEvent(level,PISTON,0,Direction.EAST.get3DDataValue()),"native extension accepts the hopper-accessed container");
            }
            if(level.getBlockEntity(DEST) instanceof PistonMovingBlockEntity)movingSeen=true;
            if(pulling){if(age>=7)verifyStickyPull();return;}
            if(age<30)return;
            verifyCase(CASES.get(index));
            if(index==1){startStickyPull();return;}
            clearFixture();index++;
            if(index>=CASES.size())finish();else startCase(index);
        }catch(Throwable e){e.printStackTrace();fail(e.getClass().getSimpleName()+": "+e.getMessage());finish();}}

        void prepare(){
            for(int x=X0;x<=X1;x++)for(int y=Y-2;y<=Y+2;y++){
                BlockPos p=new BlockPos(x,y,Z);BlockState state=level.getBlockState(p);
                if(!state.isAir()||level.getBlockEntity(p)!=null)throw new IllegalStateException("fixture not empty at "+p+": "+state);
            }
            for(int x=X0;x<=X1;x++)for(int y=Y-2;y<=Y+2;y++)original.put(new BlockPos(x,y,Z),Blocks.AIR.defaultBlockState());
            fixtureOwned=true;
            for(ItemEntity e:items())foreign.add(e.getUUID());
            checks.add("fixture positions x=8..14,y=288..292 were air before setup");
        }

        void startCase(int which){
            Block block=CASES.get(which);index=which;age=0;movingSeen=false;pulling=false;
            clearFixture();
            for(int x=X0;x<=X1;x++)level.setBlock(new BlockPos(x,Y-2,Z),Blocks.STONE.defaultBlockState(),3);
            boolean sticky=which==1;
            level.setBlock(PISTON,(sticky?Blocks.STICKY_PISTON:Blocks.PISTON).defaultBlockState()
                    .setValue(BlockStateProperties.FACING,Direction.EAST),3);
            level.setBlock(SOURCE,block.defaultBlockState(),3);
            setSlot(level.getBlockEntity(SOURCE),0,Items.DIAMOND,32);
            level.setBlock(FEEDER,Blocks.HOPPER.defaultBlockState(),3);
            setSlot(level.getBlockEntity(FEEDER),0,Items.GOLD_INGOT,16);
            level.setBlock(OUTPUT,Blocks.HOPPER.defaultBlockState(),3);
            setSlot(level.getBlockEntity(OUTPUT),0,Items.AIR,0);
            checks.add(block+" started with active feeder/output hopper ticking around the moving container");
        }

        void verifyCase(Block block){
            require(movingSeen,block+" used the native moving-block phase");
            require(level.getBlockState(SOURCE).is(Blocks.PISTON_HEAD)&&level.getBlockEntity(SOURCE)==null,
                    block+" source cell contains only the native piston head, without a second container");
            require(level.getBlockState(DEST).is(block)&&!(level.getBlockEntity(DEST) instanceof PistonMovingBlockEntity),
                    block+" reached destination and completed native animation");
            require(level.getBlockEntity(DEST) instanceof Container,block+" destination owns its container block entity");
            require(count(Items.DIAMOND)==32,block+" conserves the original 32 diamonds across all fixture inventories/drops");
            require(count(Items.GOLD_INGOT)==16,block+" conserves all 16 feeder gold ingots across inventories/drops");
            require(((Container)level.getBlockEntity(OUTPUT)).countItem(Items.DIAMOND)>0,block+" native output hopper actually extracts from the moved destination");
            checks.add(block+" hopper I/O completed during/after movement without item loss or duplication");
        }

        void startStickyPull(){
            pulling=true;age=0;
            level.setBlock(POWER,Blocks.AIR.defaultBlockState(),2);
            require(level.getBlockState(PISTON).triggerEvent(level,PISTON,1,Direction.EAST.get3DDataValue()),
                    "sticky piston accepts native retraction after shulker hopper I/O");
        }

        void verifyStickyPull(){
            require(level.getBlockState(SOURCE).is(Blocks.SHULKER_BOX)
                            && level.getBlockEntity(SOURCE) instanceof Container,
                    "sticky piston pulls the hopper-accessed shulker back into the source cell");
            require(level.getBlockState(DEST).isAir()&&level.getBlockEntity(DEST)==null,
                    "sticky pull leaves destination air with no block entity");
            require(count(Items.DIAMOND)==32&&count(Items.GOLD_INGOT)==16,
                    "sticky pull conserves both carried diamonds and feeder gold");
            checks.add("sticky pull completed through native moving-block ticks after hopper interaction");
            pulling=false;clearFixture();index++;if(index>=CASES.size())finish();else startCase(index);
        }

        void setSlot(BlockEntity entity,int slot,Item item,int count){
            if(!(entity instanceof Container c))throw new IllegalStateException("missing fixture container at "+(entity==null?"null":entity.getBlockPos()));
            c.setItem(slot,count==0?ItemStack.EMPTY:new ItemStack(item,count));entity.setChanged();
        }

        long count(Item item){long n=0;
            for(int x=X0;x<=X1;x++)for(int y=Y-2;y<=Y+2;y++){
                BlockEntity be=level.getBlockEntity(new BlockPos(x,y,Z));
                if(be instanceof Container c)for(int slot=0;slot<c.getContainerSize();slot++)if(c.getItem(slot).is(item))n+=c.getItem(slot).getCount();
            }
            trackItems();for(ItemEntity e:items())if(owned.contains(e.getUUID())&&e.getItem().is(item))n+=e.getItem().getCount();
            return n;
        }

        void trackItems(){for(ItemEntity e:items())if(!foreign.contains(e.getUUID()))owned.add(e.getUUID());}
        List<ItemEntity> items(){return level.getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(X0,Y-2,Z,X1+1,Y+3,Z+1));}

        void clearFixture(){
            if(!fixtureOwned)return;
            for(int x=X0;x<=X1;x++)for(int y=Y-2;y<=Y+2;y++){
                BlockPos p=new BlockPos(x,y,Z);if(level.getBlockEntity(p) instanceof Container c)c.clearContent();if(!level.getBlockState(p).isAir())level.setBlock(p,Blocks.AIR.defaultBlockState(),3);
            }
            trackItems();for(ItemEntity e:items())if(owned.contains(e.getUUID()))e.discard();owned.clear();
        }

        void require(boolean ok,String message){if(!ok)throw new AssertionError(message);checks.add(message);}
        void fail(String message){failures.add(message);System.err.println("GV2_PISTON_EDGE_FAIL "+message);}

        void finish(){if(done)return;done=true;
            try{
                clearFixture();for(var e:original.entrySet())level.setBlock(e.getKey(),e.getValue(),3);
                for(var e:original.entrySet())if(!level.getBlockState(e.getKey()).equals(e.getValue())||level.getBlockEntity(e.getKey())!=null)
                    throw new IllegalStateException("fixture cell not restored exactly at "+e.getKey());
                checks.add("all fixture block states restored exactly and no fixture block entities remain");
                trackItems();if(items().stream().anyMatch(e->owned.contains(e.getUUID())))throw new IllegalStateException("probe-owned item entities remain");
                checks.add("all probe-owned item entities removed; pre-existing fixture entities preserved");
            }
            catch(Throwable e){failures.add("fixture cleanup: "+e.getClass().getSimpleName()+": "+e.getMessage());}
            long key=new ChunkPos(0,0).pack();if(!wasForced&&level.getForceLoadedChunks().contains(key))level.setChunkForced(0,0,false);
            if(level.getForceLoadedChunks().contains(key)!=wasForced)failures.add("fixture forceload state was not restored");
            else checks.add("fixture chunk forceload state restored exactly");
            JsonObject report=new JsonObject();report.addProperty("status",failures.isEmpty()?"PASS":"FAIL");
            report.add("checks",new Gson().toJsonTree(checks));report.add("failures",new Gson().toJsonTree(failures));
            try{Path p=RESULT.toAbsolutePath().getParent();if(p!=null)Files.createDirectories(p);Files.writeString(RESULT,report.toString());}
            catch(Exception e){System.err.println("GV2_PISTON_EDGE_REPORT_FAILED "+e);}
            System.out.println("GV2_PISTON_EDGE_PROBE "+report);
        }
    }
}
