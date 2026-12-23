package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Measures native scheduled comparator output, not just the voltage conversion helper. */
public final class CopperComparatorProbe implements ModInitializer {
    private static final BlockPos SOURCE = new BlockPos(280,300,280), HEART = SOURCE.west(), COMPARATOR = SOURCE.east();
    private record Case(BlockState state, int voltage) {}
    private final Map<BlockPos,BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private final List<Case> cases = new ArrayList<>();
    private ServerLevel level;
    private CopperNetworks.Network network;
    private boolean done, forced, setup, pulseApplied, reinsertComparator;
    private int index, age, total, control;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {level=server.overworld();network=CopperNetworks.get(level);});
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if(done||level==null)return;
            try {if(++total>1500)throw new AssertionError("timeout case="+index+" control="+control);tick();}
            catch(Throwable failure){finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped early"));});
    }
    private void tick() {
        if(!setup) {
            var chunk=ChunkPos.containing(SOURCE);
            forced=!level.getForceLoadedChunks().contains(chunk.pack());
            level.setChunkForced(chunk.x(),chunk.z(),true);level.getChunk(chunk.x(),chunk.z());
            for(int x=277;x<=283;x++)for(int y=299;y<=301;y++)for(int z=279;z<=281;z++) {
                var pos=new BlockPos(x,y,z);
                if(level.getBlockEntity(pos)!=null)throw new AssertionError("fixture would overwrite a block entity");
                originals.put(pos,level.getBlockState(pos));
                level.setBlock(pos,y==299?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),3);
            }
            for(var family:List.of(Blocks.COPPER_BLOCK,Blocks.CUT_COPPER,Blocks.CHISELED_COPPER,Blocks.COPPER_BULB))
                for(var block:family.asList())if(CopperContacts.isConductor(block.defaultBlockState()))
                    for(int voltage:new int[]{100,500,900})cases.add(new Case(block.defaultBlockState(),voltage));
            for(var block:Blocks.COPPER_CHAIN.asList())if(CopperContacts.isConductor(block.defaultBlockState()))
                for(int voltage:new int[]{100,500,900})cases.add(new Case(block.defaultBlockState()
                        .setValue(BlockStateProperties.AXIS,Direction.Axis.X),voltage));
            for(var block:Blocks.CUT_COPPER_SLAB.asList())if(CopperContacts.isConductor(block.defaultBlockState()))
                for(int voltage:new int[]{100,500,900})cases.add(new Case(block.defaultBlockState()
                        .setValue(BlockStateProperties.SLAB_TYPE,SlabType.TOP),voltage));
            require(cases.size()==108,"all three conducting oxidation stages, waxed and unwaxed, in six native copper families");
            set(HEART,Content.MECHANISM_HEART.defaultBlockState());
            set(COMPARATOR,Blocks.COMPARATOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.WEST));
            setup=true;startCase();return;
        }
        if(index<cases.size()) {
            var test=cases.get(index);
            var component=network.members.get(SOURCE.asLong());
            if(component==null||component.dirty||component.hearts!=1||network.rebuild!=null||!network.seeds.isEmpty())return;
            if(!pulseApplied) {
                component.pulses.clear();
                component.pulses.add(new CopperData.Pulse(SOURCE.asLong(),level.getGameTime()+200,test.voltage));
                network.active.add(component);pulseApplied=true;age=0;
                if(test.voltage==500 && nonFull(test.state)) {
                    // Let the already built graph observe removal, then register a
                    // freshly placed sampler without rebuilding the conductor graph.
                    set(COMPARATOR,Blocks.AIR.defaultBlockState());reinsertComparator=true;
                }
                return;
            }
            if(reinsertComparator) {
                set(COMPARATOR,Blocks.COMPARATOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.WEST));
                reinsertComparator=false;age=0;return;
            }
            if(++age<8)return;
            int expected=test.voltage*15/1000;
            String name=BuiltInRegistries.BLOCK.getKey(test.state.getBlock()).toString();
            require(CopperNetworks.voltage(level,SOURCE)==test.voltage,"actual circuit voltage "+name+" = "+test.voltage);
            require(CopperNetworks.signal(level,SOURCE)==15,"native redstone stays 15 while voltage changes: "+name+" / "+test.voltage);
            require(output()==expected,"native comparator follows voltage "+name+" / "+test.voltage+" -> "+expected);
            require(component.comparatorOutputs.containsKey(COMPARATOR.asLong()),"comparator is registered for voltage-change notifications: "+name);
            if(nonFull(test.state)) {
                require(CopperContacts.connects(level.getBlockState(HEART),test.state,Direction.EAST),
                        "non-full conductor has real electrical contact with the heart: "+name);
                require(!CopperContacts.connects(test.state,level.getBlockState(COMPARATOR),Direction.EAST),
                        "analog sampling is independent of non-overlapping conductor/comparator shapes: "+name);
            }
            index++;if(index<cases.size())startCase();else {
                component.pulses.clear();network.active.add(component);
                control=1;age=0;set(SOURCE,Blocks.COPPER_BLOCK.waxed().oxidized().defaultBlockState());
            }
            return;
        }
        if(++age<12)return;
        switch(control) {
            case 1 -> {
                require(!CopperContacts.isConductor(level.getBlockState(SOURCE))&&CopperNetworks.voltage(level,SOURCE)==0,
                        "fully oxidized waxed copper has no electrical voltage");
                require(output()==0,"fully oxidized full copper retains zero native comparator output");
                set(SOURCE,Blocks.COPPER_CHEST.waxed().unaffected().defaultBlockState());
                var container=(Container)level.getBlockEntity(SOURCE);
                for(int slot=0;slot<container.getContainerSize();slot++)container.setItem(slot,new ItemStack(Items.COBBLESTONE,64));
                container.setChanged();level.updateNeighbourForOutputSignal(SOURCE,level.getBlockState(SOURCE).getBlock());
                control=2;age=0;
            }
            case 2 -> {
                require(!CopperContacts.isConductor(level.getBlockState(SOURCE)),"waxed copper chest remains a container, never a conductor");
                require(output()==15,"native waxed copper chest fullness comparator is retained beside a heart");
                ((Container)level.getBlockEntity(SOURCE)).clearContent();
                set(HEART,Blocks.AIR.defaultBlockState());
                set(SOURCE,Blocks.COPPER_BULB.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.LIT,true));
                control=3;age=0;
            }
            case 3 -> {
                require(CopperNetworks.comparatorVoltage(level,SOURCE)==-1,"bulb outside a heart circuit uses native input calculation");
                require(output()==15,"native lit copper bulb still outputs 15 outside a circuit");
                set(SOURCE,level.getBlockState(SOURCE).setValue(BlockStateProperties.LIT,false));control=4;age=0;
            }
            case 4 -> {
                require(output()==0,"native unlit copper bulb still outputs zero outside a circuit");
                finish(null);
            }
        }
    }
    private void startCase(){
        var state=cases.get(index).state;
        if(!level.getBlockState(SOURCE).equals(state)) {
            var old=network.members.get(SOURCE.asLong());
            if(old!=null){old.pulses.clear();network.active.add(old);}
            set(SOURCE,state);
        }
        pulseApplied=false;age=0;
    }
    private boolean nonFull(BlockState state){return state.hasProperty(BlockStateProperties.AXIS)||state.hasProperty(BlockStateProperties.SLAB_TYPE);}
    private int output(){return ((ComparatorBlockEntity)level.getBlockEntity(COMPARATOR)).getOutputSignal();}
    private void set(BlockPos pos,BlockState state){level.setBlock(pos,state,3);}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message+" (actual comparator="+(setup?output():-1)+")");checks.add(message);}
    private void finish(Throwable failure) {
        if(done)return;done=true;if(failure!=null)failure.printStackTrace();
        if(level!=null) {
            if(level.getBlockEntity(SOURCE) instanceof Container storage)storage.clearContent();
            for(var entry:originals.entrySet())level.setBlock(entry.getKey(),entry.getValue(),3);
            if(forced){var chunk=ChunkPos.containing(SOURCE);level.setChunkForced(chunk.x(),chunk.z(),false);}
        }
        try {Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(
                Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"cases",index,"error",failure==null?"":failure.toString())));}
        catch(Exception error){throw new RuntimeException(error);}
    }
}
