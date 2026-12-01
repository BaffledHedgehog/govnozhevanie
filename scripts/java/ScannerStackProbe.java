package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import java.nio.file.*;
import java.util.*;

/** Native shared-map raster and independent copper billing checks; only for an isolated test world. */
public final class ScannerStackProbe implements ModInitializer {
    private static final int RATE=200;
    private static final Path WORK=Path.of(System.getProperty("gv2.scannerStackWork"));
    private static final List<BlockPos> POS=List.of(new BlockPos(8,80,8),new BlockPos(9,80,8),new BlockPos(10,80,8));
    private static final BlockPos HEART=POS.getFirst().west(),ROD=HEART.west();
    private final List<String> checks=new ArrayList<>();
    private final List<ChunkPos> forced=new ArrayList<>();
    private final List<ItemFrame> frames=new ArrayList<>();
    private final CartographicScanner.State[] direct=new CartographicScanner.State[3];
    private ServerLevel level;private CopperNetworks.Network network;
    private MapItemSavedData map,other,powered;private int ticks,phase,wait,pixels;private boolean prepared,done;
    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();network=CopperNetworks.get(level);
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++){var c=new ChunkPos(x,z);forced.add(c);level.setChunkForced(x,z,true);}});
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped before checks finished"));});
    }
    private void tick(MinecraftServer server){if(done||level==null)return;try{
        if(++ticks>500)throw new AssertionError("timeout phase "+phase);
        if(phase==0){
            for(var c:forced)if(level.getChunkSource().getChunkNow(c.x(),c.z())==null)return;
            var stack=freshMap();map=MapItem.getSavedData(stack,level);
            for(var pos:POS){level.setBlock(pos,Content.CARTOGRAPHIC_SCANNER.defaultBlockState(),3);var frame=new ItemFrame(level,pos.above(),Direction.UP);frame.setItem(stack.copy());level.addFreshEntity(frame);frames.add(frame);}
            level.setBlock(HEART,Content.MECHANISM_HEART.defaultBlockState(),3);
            level.setBlock(ROD,Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST),3);
            prepared=true;phase=1;return;
        }
        var component=network.members.get(POS.getFirst().asLong());
        if(component==null||component.dirty||component.hearts!=1||component.corePositions.length!=3)return;
        if(phase==1){
            require(CartographicScanner.PIXELS_PER_TICK==RATE,"fourfold scanner rate is 200 pixels per tick");
            require(new ItemStack(Content.LASER_EXCHANGER_ITEM).get(DataComponents.LORE).lines().size()==2,"laser exchanger description has two native lore lines");
            for(int i=0;i<3;i++){
                require(MapItem.getSavedData(frames.get(i).getItem(),level)==map,"copied maps share native saved data");
                direct[i]=new CartographicScanner.State();direct[i].frame=frames.get(i);
                require(CartographicScanner.work(level,POS.get(i),direct[i]),"scanner "+i+" contributes work");
                require(colored(map)==(i+1)*RATE,"one/two/three scanners paint 200/400/600 distinct pixels in one tick");
            }
            require(direct[0].origin==direct[1].origin&&direct[1].origin!=direct[2].origin,"both shared and distinct scanner origins are exercised");
            require(!CartographicScanner.work(level,POS.getFirst(),direct[0])&&colored(map)==3*RATE,"one scanner cannot run twice in the same tick");
            for(int i=0;i<3;i++){var nbt=CartographicScanner.State.CODEC.encodeStart(NbtOps.INSTANCE,direct[i]).getOrThrow();direct[i].close(level);direct[i]=CartographicScanner.State.CODEC.parse(NbtOps.INSTANCE,nbt).getOrThrow();}
            phase=2;return;
        }
        if(phase==2){
            for(int i=0;i<3;i++)require(CartographicScanner.work(level,POS.get(i),direct[i]),"restored scanner resumes shared map work");
            require(colored(map)==6*RATE,"restored scanners add 600 new pixels without resampling the painted area");
            var stack=freshMap();other=MapItem.getSavedData(stack,level);frames.getFirst().setItem(stack);phase=3;return;
        }
        if(phase==3){
            require(CartographicScanner.work(level,POS.getFirst(),direct[0])&&colored(other)==RATE&&colored(map)==6*RATE,"different map ID has independent progress");
            require(CartographicScanner.work(level,POS.get(1),direct[1])&&colored(map)==7*RATE&&colored(other)==RATE,"other copies continue the original map");
            for(var state:direct)state.close(level);
            var stack=freshMap();powered=MapItem.getSavedData(stack,level);
            for(int i=0;i<3;i++){frames.get(i).setItem(stack.copy());network.data.scanners.put(POS.get(i).asLong(),new CartographicScanner.State());}
            network.data.setDirty();power(true);phase=4;return;
        }
        if(phase==4){
            if(component.voltage!=970)return;
            require(colored(powered)==3*RATE,"real copper tick paints 600 pixels with three scanners");
            require(component.voltage==970,"three working scanners each consume 10 from the 1000-point source");
            pixels=colored(powered);power(false);phase=5;return;
        }
        if(phase==5){
            if(component.voltage!=0)return;
            require(colored(powered)==pixels,"unpowered scanners stop advancing their shared map");
            Arrays.fill(powered.colors,(byte)4);powered.setDirty();power(true);phase=6;return;
        }
        if(phase==6){
            if(++wait<20)return;
            require(component.voltage==1000,"finished map charges no scanner energy");
            for(int i=0;i<3;i++){
                require(network.data.scanners.get(POS.get(i).asLong()).cursor==16384,"each scanner recognizes the completed shared map");
                require(frames.get(i).isAlive(),"powered scanner input frame survives");
            }
            finish(null);
        }
    }catch(Throwable error){finish(error);}}
    private ItemStack freshMap(){return MapItem.create(level,8,8,(byte)1,false,false);}
    private static int colored(MapItemSavedData data){int n=0;for(byte b:data.colors)if((b&255)/4!=0)n++;return n;}
    private void power(boolean on){level.setBlock(ROD,level.getBlockState(ROD).setValue(BlockStateProperties.POWERED,on),3);}
    private void require(boolean value,String message){if(!value)throw new AssertionError(message);if(!checks.contains(message))checks.add(message);}
    private void finish(Throwable error){if(done)return;done=true;try{
        for(var state:direct)if(state!=null)state.close(level);for(var frame:frames)frame.discard();
        if(prepared){for(var pos:POS)level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);level.setBlock(HEART,Blocks.AIR.defaultBlockState(),3);level.setBlock(ROD,Blocks.AIR.defaultBlockState(),3);}
        for(var c:forced)level.setChunkForced(c.x(),c.z(),false);
        var result=new LinkedHashMap<String,Object>();result.put("status",error==null?"PASS":"FAIL");result.put("checks",checks);result.put("ticks",ticks);if(error!=null){result.put("error",error.toString());error.printStackTrace();}
        Files.writeString(WORK.resolve("scanner-stack.json"),new GsonBuilder().setPrettyPrinting().create().toJson(result));
        System.out.println("GV2_SCANNER_STACK "+result);
    }catch(Throwable cleanup){throw new RuntimeException(cleanup);}finally{if(level!=null)level.getServer().halt(false);}}
}
