package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import dev.govnoshevanie2.mixin.StoryOfferFactory;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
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
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.AABB;
import java.nio.file.*;
import java.util.*;

/** Native factory clocks, stock reservation, template assembly and trade-registry regression. */
public final class ProcessorFactoryProbe implements ModInitializer {
    final List<String> checks=new ArrayList<>();
    private boolean ran;
    @Override public void onInitialize(){net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server->{
        if(ran)return;ran=true;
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
            machine.clearContent();
            var supplied=world.getServer().getStructureTemplateManager().get(FactoryStructure.TEMPLATE).orElseThrow(()->new AssertionError("packaged microprocessor factory template is missing"));
            var suppliedData=supplied.save(new CompoundTag());var suppliedPalette=suppliedData.getListOrEmpty("palette");var suppliedBlocks=suppliedData.getListOrEmpty("blocks");
            var suppliedStates=new ArrayList<BlockState>();for(int i=0;i<suppliedPalette.size();i++)suppliedStates.add(NbtUtils.readBlockState(world.holderLookup(Registries.BLOCK),suppliedPalette.getCompoundOrEmpty(i)));
            BlockPos suppliedAnchor=null;int smartCount=0;boolean hasSteel=false;
            for(int i=0;i<suppliedBlocks.size();i++){
                var block=suppliedBlocks.getCompoundOrEmpty(i);var state=suppliedStates.get(block.getIntOr("state",-1));var xyz=block.getListOrEmpty("pos");
                if(state.is(Content.MICROPROCESSOR_FACTORY)){require(suppliedAnchor==null,"one packaged controller anchor");suppliedAnchor=new BlockPos(xyz.getIntOr(0,0),xyz.getIntOr(1,0),xyz.getIntOr(2,0));}
                if(state.is(Content.SMART_MECHANISMS))smartCount++;if(state.is(Content.STEEL_BLOCK))hasSteel=true;
            }
            require(suppliedAnchor!=null && smartCount>0 && !hasSteel,"packaged structure uses smart mechanisms and keeps its controller");
            for(var rotation:Rotation.values()){
                var rotated=new HashSet<BlockPos>();Direction target=Content.MICROPROCESSOR_FACTORY.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.WEST).rotate(rotation).getValue(BlockStateProperties.HORIZONTAL_FACING);
                for(int i=0;i<suppliedBlocks.size();i++){
                    var block=suppliedBlocks.getCompoundOrEmpty(i);var state=suppliedStates.get(block.getIntOr("state",-1));if(state.isAir() || state.is(Blocks.STRUCTURE_VOID))continue;
                    var xyz=block.getListOrEmpty("pos");var source=new BlockPos(xyz.getIntOr(0,0),xyz.getIntOr(1,0),xyz.getIntOr(2,0));
                    require(rotated.add(source.subtract(suppliedAnchor).rotate(rotation)),"unique supplied structure cells after "+rotation);
                    if(state.is(Content.MICROPROCESSOR_FACTORY))require(state.rotate(rotation).getValue(BlockStateProperties.HORIZONTAL_FACING)==target,"controller facing after "+rotation);
                }
            }
            checks.add("packaged factory template has its controller, smart mechanisms, and valid transformed cells/facing in all four rotations");
            checkPackagedStructure(world,pos,old,suppliedBlocks,suppliedStates,suppliedAnchor,start+110);
            world.setBlock(pos.north(),Blocks.BARREL.defaultBlockState(),3);
            machine=(SteelFurnaceBlockEntity)world.getBlockEntity(pos);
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
            require(count(world,pos,Content.SIMPLE_CHIP)==1 && count(world,pos,Content.MEDIUM_BOARD)==1 && count(world,pos,Content.EXCELLENT_MICROCIRCUIT)==1 && count(world,pos,Content.INSTANT_MAINFRAME)==1,"four parallel products complete exactly once: "+List.of(count(world,pos,Content.SIMPLE_CHIP),count(world,pos,Content.MEDIUM_BOARD),count(world,pos,Content.EXCELLENT_MICROCIRCUIT),count(world,pos,Content.INSTANT_MAINFRAME)));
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
            require(LostEngineer.isEngineer(villager),"explicit engineer selection");int[] count={0,3,7,13,16,17};
            for(int level=1;level<=5;level++){
                villager.setVillagerData(villager.getVillagerData().withLevel(level).withProfession(world.registryAccess(),VillagerProfession.NONE));
                require(villager.getVillagerData().profession().is(VillagerProfession.TOOLSMITH),"profession cannot be lost without workstation");
                if(level>1)LostEngineer.addLevel(villager,world);
                var offers=villager.getOffers();require(offers.size()==count[level],"native tier offers "+level+" count "+offers.size());
                for(var offer:offers)require(offer.getMaxUses()==12 && offer.getXp()>0,"native trade limits and XP");
            }
            var savedOffer=villager.getOffers().getFirst();var savedAccess=(StoryOfferFactory)(Object)savedOffer;
            savedOffer.setSpecialPriceDiff(-8);savedAccess.gv2$setPriceMultiplier(.25f);StoryTrades.resetStoryPrices(villager);
            require(villager.getOffers().stream().allMatch(o->o.getSpecialPriceDiff()==0 && ((StoryOfferFactory)(Object)o).gv2$getPriceMultiplier()==0),"saved engineer offers retain declared prices after reputation and demand updates");
            var book=villager.getOffers().stream().filter(o->o.getResult().is(Items.KNOWLEDGE_BOOK)).toList();require(book.size()==6,"six unlock books including smart mechanisms, life mask, camera and tracking bug");
            require(villager.getOffers().getLast().getResult().is(Content.UNREACHABLE_GEM),"master reward");
            for(var offer:villager.getOffers())offer.increaseUses();villager.restock();require(villager.getOffers().stream().allMatch(o->o.getUses()==0),"native restock resets uses");
            var preserved=villager.getOffers().getFirst();preserved.increaseUses();int preservedUses=preserved.getUses();
            var recentBooks=Set.of("smart_mechanisms","life_factor_masker","tracking_bug","surveillance_camera");
            villager.getOffers().removeIf(o->o.getResult().is(Items.KNOWLEDGE_BOOK) && o.getResult().get(DataComponents.RECIPES)!=null
                    && o.getResult().get(DataComponents.RECIPES).stream().anyMatch(recipe->recentBooks.contains(recipe.identifier().getPath())));
            LostEngineer.reconcileOffers(villager,world);int restoredCount=villager.getOffers().size();
            var restoredRecipes=new HashSet<String>();for(var offer:villager.getOffers())if(offer.getResult().is(Items.KNOWLEDGE_BOOK)){
                var recipes=offer.getResult().get(DataComponents.RECIPES);if(recipes!=null)recipes.forEach(recipe->restoredRecipes.add(recipe.identifier().getPath()));
            }
            require(villager.getOffers().stream().filter(o->o.getResult().is(Items.KNOWLEDGE_BOOK)).count()==6 && restoredRecipes.containsAll(recentBooks),"missing saved engineer book offers are restored");
            var stale=villager.getOffers().getFirst();int expectedPrice=stale.getBaseCostA().getCount();var expectedName=stale.getResult().get(DataComponents.CUSTOM_NAME);
            var staleResult=stale.getResult().copy();staleResult.set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("old fixture result"));
            villager.getOffers().set(0,StoryOfferFactory.govnoshevanie2$offer(new net.minecraft.world.item.trading.ItemCost(stale.getBaseCostA().getItem(),64),stale.getItemCostB(),staleResult,stale.getUses(),stale.getMaxUses(),stale.shouldRewardExp(),-5,stale.getXp(),.25f,stale.getDemand()));
            LostEngineer.reconcileOffers(villager,world);
            var preservedNow=villager.getOffers().stream().filter(o->o.getResult().getItem()==preserved.getResult().getItem() && java.util.Objects.equals(o.getResult().get(DataComponents.RECIPES),preserved.getResult().get(DataComponents.RECIPES))).findFirst().orElseThrow();
            var refreshedNow=villager.getOffers().stream().filter(o->o.getResult().getItem()==stale.getResult().getItem() && java.util.Objects.equals(o.getResult().get(DataComponents.RECIPES),stale.getResult().get(DataComponents.RECIPES))).findFirst().orElseThrow();
            require(villager.getOffers().size()==restoredCount && preservedNow.getUses()==preservedUses,"offer reconciliation is idempotent and preserves saved offer uses");
            require(refreshedNow.getBaseCostA().getCount()==expectedPrice && java.util.Objects.equals(refreshedNow.getResult().get(DataComponents.CUSTOM_NAME),expectedName),"saved engineer receives updated prices and result components");
            checks.add("all 17 native datapack engineer trades, six recipe books, saved-book reconciliation, five levels, workstation independence and native restock");
        }finally{villager.discard();}
    }
    private void checkPackagedStructure(ServerLevel world,BlockPos controller,Map<BlockPos,BlockState> original,ListTag blocks,List<BlockState> states,BlockPos anchor,long time){
        var cleanup=new HashSet<BlockPos>();var initialController=world.getBlockState(controller);
        try{
            for(var rotation:Rotation.values()){
                for(var pos:cleanup)if(!pos.equals(controller))world.setBlock(pos,original.get(pos),3);
                cleanup.clear();world.setBlock(controller,Blocks.AIR.defaultBlockState(),3);
                Direction target=Content.MICROPROCESSOR_FACTORY.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.WEST).rotate(rotation).getValue(BlockStateProperties.HORIZONTAL_FACING);
                var ownerState=Content.MICROPROCESSOR_FACTORY.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,target);
                BlockPos smartPos=null;BlockState smartState=null;
                for(int i=0;i<blocks.size();i++){
                    var block=blocks.getCompoundOrEmpty(i);var state=states.get(block.getIntOr("state",-1));if(state.isAir() || state.is(Blocks.STRUCTURE_VOID))continue;
                    var xyz=block.getListOrEmpty("pos");var source=new BlockPos(xyz.getIntOr(0,0),xyz.getIntOr(1,0),xyz.getIntOr(2,0));if(source.equals(anchor))continue;
                    var at=controller.offset(source.subtract(anchor).rotate(rotation));var actual=state.rotate(rotation);world.getChunk(at);original.putIfAbsent(at,world.getBlockState(at));
                    world.setBlock(at,actual,3);cleanup.add(at);if(state.is(Content.SMART_MECHANISMS)){smartPos=at;smartState=actual;}
                }
                require(smartPos!=null,"full supplied structure includes smart mechanisms");
                world.getChunk(controller);world.setBlock(controller,ownerState,3);cleanup.add(controller);
                var machine=(SteelFurnaceBlockEntity)world.getBlockEntity(controller);require(machine!=null,"supplied controller block entity");
                ((ServerLevelData)world.getLevelData()).setGameTime(time++);require(machine.assembled(),"full packaged structure assembles in "+rotation);
                world.setBlock(smartPos,Blocks.AIR.defaultBlockState(),3);((ServerLevelData)world.getLevelData()).setGameTime(time++);require(!machine.assembled(),"missing smart mechanism invalidates "+rotation);
                world.setBlock(smartPos,smartState,3);((ServerLevelData)world.getLevelData()).setGameTime(time++);require(machine.assembled(),"restored smart mechanism reassembles "+rotation);
            }
            checks.add("actual packaged factory structure assembles in four orientations and invalidates/restores on a smart-mechanism change");
        }finally{
            for(var pos:cleanup)if(!pos.equals(controller))world.setBlock(pos,original.get(pos),3);
            world.setBlock(controller,Blocks.AIR.defaultBlockState(),3);if(!initialController.isAir())world.setBlock(controller,initialController,3);
        }
    }
    private static void step(SteelFurnaceBlockEntity machine,ServerLevel world,long time,int energy){((ServerLevelData)world.getLevelData()).setGameTime(time);int price=machine.requestedEnergy(energy);if(price>0)require(machine.work(world),"paid work refused");machine.checkPowerGap();}
    private static int count(ServerLevel world,BlockPos pos,Item item){int stored=0;if(world.getBlockEntity(pos.north()) instanceof net.minecraft.world.Container c)for(int slot=0;slot<c.getContainerSize();slot++)if(c.getItem(slot).is(item))stored+=c.getItem(slot).getCount();return stored+world.getEntitiesOfClass(ItemEntity.class,new AABB(pos).inflate(3)).stream().filter(e->e.getItem().is(item)).mapToInt(e->e.getItem().getCount()).sum();}
    private static void clearDrops(ServerLevel world,BlockPos pos){if(world.getBlockEntity(pos.north()) instanceof net.minecraft.world.Container c)c.clearContent();world.getEntitiesOfClass(ItemEntity.class,new AABB(pos).inflate(3)).forEach(Entity::discard);}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
