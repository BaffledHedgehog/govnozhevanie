package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.AABB;
import java.nio.file.*;
import java.util.*;

/** Native factory clocks, stock reservation, template assembly and trade-registry regression. */
public final class ProcessorFactoryProbe implements ModInitializer {
    final List<String> checks=new ArrayList<>();
    @Override public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        String error="";var world=server.overworld();long oldTime=world.getGameTime();var old=new LinkedHashMap<BlockPos,BlockState>();
        try{
            for(String recipe:List.of("silicon_smelter","microprocessor_factory"))require(world.recipeAccess().byKey(net.minecraft.resources.ResourceKey.create(Registries.RECIPE,Govnoshevanie2.id(recipe))).isPresent(),"native crafting recipe loaded: "+recipe);
            BlockPos pos=new BlockPos(10,250,10);world.getChunk(pos);world.getChunk(pos.south());
            for(var p:List.of(pos,pos.south(),pos.north())){require(world.getBlockState(p).isAir(),"fixture must be empty");old.put(p,world.getBlockState(p));}
            world.setBlock(pos.north(),Blocks.BARREL.defaultBlockState(),3);
            world.setBlock(pos,Content.SILICON_SMELTER.defaultBlockState(),3);
            var machine=(SteelFurnaceBlockEntity)world.getBlockEntity(pos);
            require(machine!=null && machine.getContainerSize()==2,"native shared block entity");
            require(net.minecraft.world.level.block.entity.HopperBlockEntity.addItem(null,machine,new ItemStack(Items.COAL),Direction.UP).isEmpty(),"native hopper fuel insertion");
            require(net.minecraft.world.level.block.entity.HopperBlockEntity.addItem(null,machine,new ItemStack(Items.SAND,2),Direction.DOWN).isEmpty(),"native hopper sand insertion");
            long start=oldTime+100;
            for(int i=0;i<30;i++)step(machine,world,start+i,300);
            ((ServerLevelData)world.getLevelData()).setGameTime(start+32);machine.checkPowerGap();require(machine.progress()==0,"unpaid tick resets progress");
            require(machine.getItem(0).getCount()==1 && machine.getItem(1).getCount()==2,"power failure preserves inputs");
            for(int i=0;i<59;i++)step(machine,world,start+40+i,300);
            require(machine.getItem(0).getCount()==1,"no early silicon output");
            var out=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,world.registryAccess());machine.saveWithoutMetadata(out);
            var reloaded=new SteelFurnaceBlockEntity(pos,world.getBlockState(pos));
            reloaded.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),out.buildResult()));reloaded.setLevel(world);
            step(reloaded,world,start+99,300);
            require(reloaded.isEmpty() && count(world,pos,Content.SILICON_BALL)==1,"60 paid ticks, persisted clocks, exact silicon output: progress="+reloaded.progress()+" input="+reloaded.getItem(0)+"/"+reloaded.getItem(1)+" drops="+count(world,pos,Content.SILICON_BALL)+" clocks="+out.buildResult());
            machine.clearContent();clearDrops(world,pos);
            checks.add("silicon: 300 energy x60 ticks, gap reset, preserved inputs, save/reload and one output");
            world.setBlock(pos,Content.MICROPROCESSOR_FACTORY.defaultBlockState(),3);
            machine=(SteelFurnaceBlockEntity)world.getBlockEntity(pos);
            for(var entry:Map.of(0,new ItemStack(Content.SILICON_BALL,64),1,new ItemStack(Items.COPPER_NUGGET,8),2,new ItemStack(Items.SULFUR,4),3,new ItemStack(Items.GOLD_INGOT,26),4,new ItemStack(Items.IRON_INGOT,5),5,new ItemStack(Content.STEEL_INGOT,12),6,new ItemStack(Content.UNREACHABLE_GEM,4),7,new ItemStack(Items.GLASS_PANE),8,new ItemStack(Items.GLASS)).entrySet())machine.setItem(entry.getKey(),entry.getValue());
            require(machine.requestedEnergy(20_000)==0 && !machine.assembled(),"missing actual structure disables production");
            var template=world.getServer().getStructureTemplateManager().getOrCreate(FactoryStructure.TEMPLATE);
            CompoundTag templateData=new CompoundTag();var palette=new ListTag();palette.add(NbtUtils.writeBlockState(Content.MICROPROCESSOR_FACTORY.defaultBlockState()));palette.add(NbtUtils.writeBlockState(Blocks.IRON_BLOCK.defaultBlockState()));templateData.put("palette",palette);
            var blocks=new ListTag();for(int z=0;z<2;z++){var block=new CompoundTag();var xyz=new ListTag();xyz.add(IntTag.valueOf(0));xyz.add(IntTag.valueOf(0));xyz.add(IntTag.valueOf(z));block.put("pos",xyz);block.putInt("state",z);blocks.add(block);}templateData.put("blocks",blocks);var size=new ListTag();size.add(IntTag.valueOf(1));size.add(IntTag.valueOf(1));size.add(IntTag.valueOf(2));templateData.put("size",size);
            template.load(world.holderLookup(Registries.BLOCK),templateData);
            // Recreate controller to read the just-installed synthetic test template.
            machine.clearContent();machine.setRemoved();world.setBlock(pos,Blocks.AIR.defaultBlockState(),3);world.setBlock(pos,Content.MICROPROCESSOR_FACTORY.defaultBlockState(),3);
            machine=(SteelFurnaceBlockEntity)world.getBlockEntity(pos);
            require(!machine.assembled(),"incomplete synthetic structure rejected");
            world.setBlock(pos.south(),Blocks.IRON_BLOCK.defaultBlockState(),3);((ServerLevelData)world.getLevelData()).setGameTime(start+101);require(machine.assembled(),"structure change enables assembly");
            machine.setItem(0,new ItemStack(Content.SILICON_BALL,64));machine.setItem(1,new ItemStack(Items.COPPER_NUGGET,8));machine.setItem(2,new ItemStack(Items.SULFUR,4));machine.setItem(3,new ItemStack(Items.GOLD_INGOT,26));machine.setItem(4,new ItemStack(Items.IRON_INGOT,5));machine.setItem(5,new ItemStack(Content.STEEL_INGOT,12));machine.setItem(6,new ItemStack(Content.UNREACHABLE_GEM,4));machine.setItem(7,new ItemStack(Items.GLASS_PANE));machine.setItem(8,new ItemStack(Items.GLASS));
            require(machine.requestedEnergy(13900)==13900,"all four lanes reserve exact sum of 13900 energy");
            for(int i=0;i<12000;i++)step(machine,world,start+102+i,13900);
            require(count(world,pos,Content.SIMPLE_CHIP)==1 && count(world,pos,Content.MEDIUM_BOARD)==1 && count(world,pos,Content.EXCELLENT_MICROCIRCUIT)==1 && count(world,pos,Content.INSTANT_MAINFRAME)==1,"four parallel products complete exactly once");
            require(machine.getItem(0).getCount()==8 && machine.getItem(2).isEmpty(),"parallel lanes consume exactly 56 silicon and four sulfur");
            machine.clearContent();clearDrops(world,pos);
            world.setBlock(pos.south(),Blocks.AIR.defaultBlockState(),3);((ServerLevelData)world.getLevelData()).setGameTime(start+13000);require(!machine.assembled(),"broken structure disables production again");
            checks.add("template controller anchor, construction change invalidation and four concurrent recipes with exact stock/energy accounting");
            checkTrades(world);
        }catch(Throwable failure){error=failure.toString();failure.printStackTrace();}
        finally{
            for(var p:old.keySet()){if(world.getBlockEntity(p) instanceof SteelFurnaceBlockEntity machine)machine.clearContent();}
            if(!old.isEmpty())clearDrops(world,old.keySet().iterator().next());
            old.forEach((p,state)->world.setBlock(p,state,3));
            ((ServerLevelData)world.getLevelData()).setGameTime(oldTime);world.getServer().getStructureTemplateManager().remove(FactoryStructure.TEMPLATE);
        }
        try{var report=Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error);String json=new GsonBuilder().setPrettyPrinting().create().toJson(report);Files.writeString(Path.of(System.getProperty("gv2.processorReport")),json);System.out.println("PROCESSOR_FACTORY_PROBE "+json);}catch(Exception failure){throw new RuntimeException(failure);}
    });}
    private void checkTrades(ServerLevel world){
        Villager villager=new Villager(EntityTypes.VILLAGER,world);var tag=new CompoundTag();LostEngineer.prepareSummon(tag);villager.load(TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),tag));
        try{
            require(LostEngineer.isEngineer(villager),"explicit engineer selection");int[] count={0,3,6,9,12,13};
            for(int level=1;level<=5;level++){
                villager.setVillagerData(villager.getVillagerData().withLevel(level).withProfession(world.registryAccess(),VillagerProfession.NONE));
                require(villager.getVillagerData().profession().is(VillagerProfession.TOOLSMITH),"profession cannot be lost without workstation");
                if(level>1)LostEngineer.addLevel(villager,world);
                var offers=villager.getOffers();require(offers.size()==count[level],"native tier offers "+level+" count "+offers.size());
                for(var offer:offers)require(offer.getMaxUses()==12 && offer.getXp()>0,"native trade limits and XP");
            }
            var book=villager.getOffers().stream().filter(o->o.getResult().is(Items.KNOWLEDGE_BOOK)).toList();require(book.size()==2,"two unlock books");
            require(villager.getOffers().getLast().getResult().is(Content.UNREACHABLE_GEM),"master reward");
            for(var offer:villager.getOffers())offer.increaseUses();villager.restock();require(villager.getOffers().stream().allMatch(o->o.getUses()==0),"native restock resets uses");
            checks.add("all 13 native datapack engineer trades, two recipe books, five levels, workstation independence and native restock");
        }finally{villager.discard();}
    }
    private static void step(SteelFurnaceBlockEntity machine,ServerLevel world,long time,int energy){((ServerLevelData)world.getLevelData()).setGameTime(time);int price=machine.requestedEnergy(energy);if(price>0)require(machine.work(world),"paid work refused");machine.checkPowerGap();}
    private static int count(ServerLevel world,BlockPos pos,Item item){int stored=0;if(world.getBlockEntity(pos.north()) instanceof net.minecraft.world.Container c)for(int slot=0;slot<c.getContainerSize();slot++)if(c.getItem(slot).is(item))stored+=c.getItem(slot).getCount();return stored+world.getEntitiesOfClass(ItemEntity.class,new AABB(pos).inflate(3)).stream().filter(e->e.getItem().is(item)).mapToInt(e->e.getItem().getCount()).sum();}
    private static void clearDrops(ServerLevel world,BlockPos pos){if(world.getBlockEntity(pos.north()) instanceof net.minecraft.world.Container c)c.clearContent();world.getEntitiesOfClass(ItemEntity.class,new AABB(pos).inflate(3)).forEach(Entity::discard);}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
