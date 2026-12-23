package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import java.nio.file.*;
import java.util.*;

/** Real native links, codec persistence, piston movement and compass conservation. */
public final class WirelessMultiProbe implements ModInitializer {
    private final Map<BlockPos,BlockState> original=new LinkedHashMap<>();
    private final List<String> checks=new ArrayList<>();
    private ServerLevel level;private ServerPlayer actor;private boolean forced,done;private int age;
    private final BlockPos tx=new BlockPos(4,300,4),tx2=new BlockPos(4,300,10),rx=new BlockPos(12,300,4),rx2=new BlockPos(12,300,10);
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();forced=level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));level.setChunkForced(0,0,true);level.getChunk(0,0);});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done||++age<50)return;done=true;String error="";
            try{actor=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2WirelessMulti"));actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);run();}
            catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
            finally{
                for(var pos:List.copyOf(original.keySet()))if(level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving)moving.finalTick();
                original.forEach((pos,state)->level.setBlock(pos,state,2));drops().forEach(ItemEntity::discard);
                if(actor!=null)actor.discard();if(!forced)level.setChunkForced(0,0,false);
                try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}
            }
        });
    }
    private void run(){
        for(var pos:List.of(tx,tx2))set(pos,Content.REDSTONE_TRANSMITTER.defaultBlockState());
        for(var pos:List.of(rx,rx2))set(pos,Content.REDSTONE_RECEIVER.defaultBlockState());
        insert(tx,rx,"first");input(tx,6);
        insert(tx,rx2,"second");WirelessRedstone.update(level,tx,false);
        require(power(rx2)==6,"appending receiver to a powered sender immediately uses unchanged cached input");
        insert(tx2,rx,"third");
        var duplicate=compass(rx,"duplicate");WirelessRedstone.use(level,tx,false,actor,duplicate);
        require(duplicate.getCount()==1&&slots(tx).size()==2,"duplicate target leaves held compass and installed rows unchanged");
        input(tx,6);input(tx2,11);
        require(power(rx)==11&&power(rx2)==6,"one sender drives many receivers and many senders merge by maximum");
        WirelessRedstone.use(level,tx,false,actor,ItemStack.EMPTY);
        require(drops().size()==1&&drops().getFirst().getItem().getHoverName().getString().equals("second"),"empty hand ejects only last inserted compass with custom metadata");
        require(power(rx2)==0&&power(rx)==11&&slots(tx).size()==1,"extracting one target preserves other sender and receiver links");
        var recovered=drops().getFirst().getItem().copy();drops().getFirst().discard();WirelessRedstone.use(level,tx,false,actor,recovered);WirelessRedstone.update(level,tx,false);
        require(recovered.isEmpty()&&power(rx2)==6,"reinsertion restores only its receiver");
        codec(tx,2);
        var moved=push(tx,Direction.EAST);require(slots(tx.east()).size()==2&&slots(tx).isEmpty(),"native sender piston retains all compass slots");moved.finalTick();
        input(tx.east(),6);require(power(rx)==11&&power(rx2)==6,"moved sender still feeds all recipients");codec(tx.east(),2);
        set(rx,Blocks.AIR.defaultBlockState());set(rx,Content.REDSTONE_RECEIVER.defaultBlockState());WirelessRedstone.update(level,rx,true);
        require(power(rx)==11,"receiver replacement preserves stored bound compasses and reconnects maximum input");
        set(tx.east(),Blocks.AIR.defaultBlockState());set(tx2,Blocks.AIR.defaultBlockState());
        require(compassCount()==3,"breaking two transmitters drops every stored compass exactly once");
        set(tx.east(),Blocks.AIR.defaultBlockState());require(compassCount()==3,"repeated break cannot duplicate removed slots");
        var names=new HashSet<String>();for(var e:drops())names.add(e.getItem().getHoverName().getString());require(names.equals(Set.of("first","second","third")),"all three original compass metadata survive movement and break");drops().forEach(ItemEntity::discard);
        // Receiver-only movement updates each stored target without dropping any item.
        set(tx2,Content.REDSTONE_TRANSMITTER.defaultBlockState());insert(tx2,rx,"receiver-move-a");insert(tx2,rx2,"receiver-move-b");input(tx2,9);
        moved=push(rx,Direction.EAST);moved.finalTick();WirelessRedstone.update(level,rx.east(),true);
        require(slots(tx2).size()==2&&target(slots(tx2).getFirst().compass()).equals(global(rx.east()))&&target(slots(tx2).getLast().compass()).equals(global(rx2)),"moving one receiver retargets only its compass among multiple slots");
        require(power(rx.east())==9&&power(rx2)==9&&compassCount()==0,"receiver motion retains all outputs and emits no stored items");
        set(tx2,Blocks.AIR.defaultBlockState());require(compassCount()==2,"receiver-motion transmitter break emits two compasses once");drops().forEach(ItemEntity::discard);
        // One piston atomically relocates an adjacent receiver and multi-target sender.
        var chainRx=new BlockPos(8,300,8);var chainTx=chainRx.east();
        set(chainRx,Content.REDSTONE_RECEIVER.defaultBlockState());set(chainTx,Content.REDSTONE_TRANSMITTER.defaultBlockState());
        insert(chainTx,chainRx,"chain-local");insert(chainTx,rx2,"chain-remote");input(chainTx,7);
        moved=push(chainRx,Direction.EAST);var second=level.getBlockEntity(chainTx.east());require(second instanceof PistonMovingBlockEntity,"native chain moves both endpoints");moved.finalTick();((PistonMovingBlockEntity)second).finalTick();
        var finalTx=chainTx.east();require(slots(finalTx).size()==2&&target(slots(finalTx).getFirst().compass()).equals(global(chainRx.east())),"atomic mixed endpoint move keeps all rows and retargets local receiver");
        input(finalTx,7);WirelessRedstone.update(level,chainRx.east(),true);require(power(chainRx.east())==7&&power(rx2)==7,"both-endpoint piston movement retains local and remote signals");codec(finalTx,2);
        set(finalTx,Blocks.AIR.defaultBlockState());require(compassCount()==2,"mixed-endpoint movement then break conserves both compasses");
    }
    private void codec(BlockPos sender,int count){
        var data=level.getServer().overworld().getDataStorage().computeIfAbsent(WirelessRedstone.Data.TYPE);
        var ops=level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var encoded=WirelessRedstone.Data.CODEC.encodeStart(ops,data).getOrThrow();var copy=WirelessRedstone.Data.CODEC.parse(ops,encoded).getOrThrow();
        var restored=copy.slots.getOrDefault(global(sender),List.of());require(restored.size()==count,"actual saved-data flat row codec retains every sender slot");
        for(int i=0;i<count;i++)require(ItemStack.isSameItemSameComponents(restored.get(i).compass(),slots(sender).get(i).compass()),"codec preserves full compass components");
        // A pre-multi save is exactly the same flat codec with one row per sender.
        var legacy=new WirelessRedstone.Data(List.of(global(rx)),List.of(new WirelessRedstone.Slot(global(tx),compass(rx,"legacy"))));
        var old=WirelessRedstone.Data.CODEC.parse(ops,WirelessRedstone.Data.CODEC.encodeStart(ops,legacy).getOrThrow()).getOrThrow();
        require(old.slots.get(global(tx)).size()==1,"single-slot legacy records remain readable");
    }
    private List<WirelessRedstone.Slot> slots(BlockPos sender){return level.getServer().overworld().getDataStorage().computeIfAbsent(WirelessRedstone.Data.TYPE).slots.getOrDefault(global(sender),List.of());}
    private GlobalPos global(BlockPos pos){return GlobalPos.of(level.dimension(),pos);}
    private GlobalPos target(ItemStack stack){return stack.get(DataComponents.LODESTONE_TRACKER).target().orElseThrow();}
    private ItemStack compass(BlockPos receiver,String name){var stack=new ItemStack(Items.COMPASS);stack.set(DataComponents.LODESTONE_TRACKER,new LodestoneTracker(Optional.of(global(receiver)),false));stack.set(DataComponents.CUSTOM_NAME,Component.literal(name));return stack;}
    private void insert(BlockPos sender,BlockPos receiver,String name){var stack=compass(receiver,name);WirelessRedstone.use(level,sender,false,actor,stack);require(stack.isEmpty(),"one physical compass installed: "+name);}
    private void input(BlockPos sender,int strength){set(sender.above(),Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE.defaultBlockState().setValue(BlockStateProperties.POWER,strength));WirelessRedstone.update(level,sender,false);}
    private int power(BlockPos pos){return level.getBlockState(pos).getValue(BlockStateProperties.POWER);}
    private PistonMovingBlockEntity push(BlockPos source,Direction direction){var piston=source.relative(direction.getOpposite());
        set(piston,Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING,direction));set(piston.north(),Blocks.REDSTONE_BLOCK.defaultBlockState());
        for(int i=1;i<=3;i++){var pos=source.relative(direction,i);if(!original.containsKey(pos)){require(level.getBlockEntity(pos)==null,"piston fixture destination has no block entity");original.put(pos,level.getBlockState(pos));}}
        require(level.getBlockState(piston).triggerEvent(level,piston,0,direction.get3DDataValue()),"native piston extension succeeds");
        var moving=level.getBlockEntity(source.relative(direction));require(moving instanceof PistonMovingBlockEntity,"moving endpoint carrier exists");return (PistonMovingBlockEntity)moving;
    }
    private List<ItemEntity> drops(){return level.getEntitiesOfClass(ItemEntity.class,new AABB(0,297,0,16,305,16),e->e.getItem().is(Items.COMPASS));}
    private int compassCount(){return drops().stream().mapToInt(e->e.getItem().getCount()).sum();}
    private void set(BlockPos pos,BlockState state){if(!original.containsKey(pos)){if(level.getBlockEntity(pos)!=null)throw new AssertionError("occupied fixture block entity "+pos);original.put(pos.immutable(),level.getBlockState(pos));}level.setBlock(pos,state,2);}
    private void require(boolean value,String detail){if(!value)throw new AssertionError(detail);checks.add(detail);}
}
