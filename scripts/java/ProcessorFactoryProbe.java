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
import net.minecraft.world.level.block.entity.HopperBlockEntity;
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
            require(machine.getContainerSize()==10 && machine.machineInputSlot(new ItemStack(Items.RESIN_BRICK))==9,"resin brick uses new factory slot 9");
            for(var entry:Map.of(0,new ItemStack(Content.SILICON_BALL,64),1,new ItemStack(Items.COPPER_NUGGET,8),2,new ItemStack(Items.SULFUR,4),3,new ItemStack(Items.GOLD_INGOT,26),4,new ItemStack(Items.IRON_INGOT,5),5,new ItemStack(Content.STEEL_INGOT,12),6,new ItemStack(Content.UNREACHABLE_GEM,4),7,new ItemStack(Items.GLASS_PANE),8,new ItemStack(Items.GLASS),9,new ItemStack(Items.RESIN_BRICK)).entrySet())machine.setItem(entry.getKey(),entry.getValue());
            machine.setItem(9,ItemStack.EMPTY);
            var legacyData=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,world.registryAccess());machine.saveWithoutMetadata(legacyData);
            var legacyReload=new SteelFurnaceBlockEntity(pos,world.getBlockState(pos));legacyReload.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),legacyData.buildResult()));
            require(legacyReload.getContainerSize()==10 && legacyReload.getItem(0).getCount()==64 && legacyReload.getItem(8).is(Items.GLASS) && legacyReload.getItem(9).isEmpty(),"legacy 9-slot save preserves slots 0-8 and leaves new slot empty");
            machine.setItem(9,ItemStack.EMPTY);
            require(HopperBlockEntity.addItem(null,machine,new ItemStack(Items.RESIN_BRICK),Direction.UP).isEmpty() && machine.getItem(9).is(Items.RESIN_BRICK),"native hopper routes resin brick to slot 9");
            machine.setItem(9,ItemStack.EMPTY);
            require(MachineInventory.insert(machine,new ItemStack(Items.RESIN_BRICK),Direction.UP)==1 && machine.getItem(9).is(Items.RESIN_BRICK),"conveyor insertion routes resin brick to slot 9");
            machine.setItem(9,ItemStack.EMPTY);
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
            require(machine.requestedEnergy(13900)==13300,"medium board lane stays idle without resin brick");
            require(HopperBlockEntity.addItem(null,machine,new ItemStack(Items.RESIN_BRICK),Direction.UP).isEmpty(),"native hopper inserts the medium-board resin brick");
            require(MachineInventory.insert(machine,new ItemStack(Items.RESIN_BRICK),Direction.UP)==1 && machine.getItem(9).getCount()==2,"conveyor input merges compatible resin bricks in slot 9");
            machine.setItem(9,new ItemStack(Items.RESIN_BRICK));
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
            checkCookedCodPromotion(world);
            checkEngineerFoodBookPrices(world);
            Villager villager=new Villager(EntityTypes.VILLAGER,world);var tag=new CompoundTag();LostEngineer.prepareSummon(tag);villager.load(TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),tag));
        try{
            require(LostEngineer.isEngineer(villager),"explicit engineer selection");int[] count={0,3,7,16,19,22};
            for(int level=1;level<=5;level++){
                villager.setVillagerData(villager.getVillagerData().withLevel(level).withProfession(world.registryAccess(),VillagerProfession.NONE));
                require(villager.getVillagerData().profession().is(VillagerProfession.TOOLSMITH),"profession cannot be lost without workstation");
                if(level>1)LostEngineer.addLevel(villager,world);
                var offers=villager.getOffers();require(offers.size()==count[level],"native tier offers "+level+" count "+offers.size());
                for(var offer:offers)require(offer.getMaxUses()==12 && offer.getXp()>0,"native trade limits and XP: tier="+level+" result="+offer.getResult()+" uses="+offer.getMaxUses()+" xp="+offer.getXp());
            }
            var savedOffer=villager.getOffers().getFirst();var savedAccess=(StoryOfferFactory)(Object)savedOffer;
            savedOffer.setSpecialPriceDiff(-8);savedAccess.gv2$setPriceMultiplier(.25f);StoryTrades.resetStoryPrices(villager);
            require(villager.getOffers().stream().allMatch(o->o.getSpecialPriceDiff()==0 && ((StoryOfferFactory)(Object)o).gv2$getPriceMultiplier()==0),"saved engineer offers retain declared prices after reputation and demand updates");
            var book=villager.getOffers().stream().filter(o->o.getResult().is(Items.KNOWLEDGE_BOOK)).toList();require(book.size()==10,"ten unlock books including the electric lamp, advanced armor, configurator and roof sensor");
            require(villager.getOffers().stream().anyMatch(offer->offer.getResult().is(Content.UNREACHABLE_GEM)),"master gem reward");
            require(villager.getOffers().stream().anyMatch(offer->offer.getResult().is(Items.ELYTRA)
                    && offer.getResult().getCount()==1 && offer.getItemCostA().item().value()==Content.UNREACHABLE_GEM
                    && offer.getItemCostA().count()==16),"master sells one elytra for sixteen unreachable gems");
            for(var offer:villager.getOffers())offer.increaseUses();villager.restock();require(villager.getOffers().stream().allMatch(o->o.getUses()==0),"native restock resets uses");
            var preserved=villager.getOffers().getFirst();preserved.increaseUses();int preservedUses=preserved.getUses();
            var recentBooks=Set.of("smart_mechanisms","life_factor_masker","tracking_bug","surveillance_camera","advanced_helmet","armor_configurator");
            villager.getOffers().removeIf(o->o.getResult().is(Items.KNOWLEDGE_BOOK) && o.getResult().get(DataComponents.RECIPES)!=null
                    && o.getResult().get(DataComponents.RECIPES).stream().anyMatch(recipe->recentBooks.contains(recipe.identifier().getPath())));
            LostEngineer.reconcileOffers(villager,world);int restoredCount=villager.getOffers().size();
            var restoredRecipes=new HashSet<String>();for(var offer:villager.getOffers())if(offer.getResult().is(Items.KNOWLEDGE_BOOK)){
                var recipes=offer.getResult().get(DataComponents.RECIPES);if(recipes!=null)recipes.forEach(recipe->restoredRecipes.add(recipe.identifier().getPath()));
            }
            require(villager.getOffers().stream().filter(o->o.getResult().is(Items.KNOWLEDGE_BOOK)).count()==10 && restoredRecipes.containsAll(recentBooks),"missing saved engineer book offers are restored");
            var stale=villager.getOffers().getFirst();int expectedPrice=stale.getBaseCostA().getCount();var expectedName=stale.getResult().get(DataComponents.CUSTOM_NAME);
            var staleResult=stale.getResult().copy();staleResult.set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("old fixture result"));
            villager.getOffers().set(0,StoryOfferFactory.govnoshevanie2$offer(new net.minecraft.world.item.trading.ItemCost(stale.getBaseCostA().getItem(),64),stale.getItemCostB(),staleResult,stale.getUses(),stale.getMaxUses(),stale.shouldRewardExp(),-5,stale.getDemand(),.25f,stale.getXp()));
            LostEngineer.reconcileOffers(villager,world);
            var preservedNow=villager.getOffers().stream().filter(o->o.getResult().getItem()==preserved.getResult().getItem() && java.util.Objects.equals(o.getResult().get(DataComponents.RECIPES),preserved.getResult().get(DataComponents.RECIPES))).findFirst().orElseThrow();
            var refreshedNow=villager.getOffers().stream().filter(o->o.getResult().getItem()==stale.getResult().getItem() && java.util.Objects.equals(o.getResult().get(DataComponents.RECIPES),stale.getResult().get(DataComponents.RECIPES))).findFirst().orElseThrow();
            require(villager.getOffers().size()==restoredCount && preservedNow.getUses()==preservedUses,"offer reconciliation is idempotent and preserves saved offer uses");
            require(refreshedNow.getBaseCostA().getCount()==expectedPrice && java.util.Objects.equals(refreshedNow.getResult().get(DataComponents.CUSTOM_NAME),expectedName),"saved engineer receives updated prices and result components");
            checks.add("all 22 native datapack engineer trades, ten recipe books, saved-book reconciliation, five levels, workstation independence and native restock");
        }finally{villager.discard();}
    }
    private void checkCookedCodPromotion(ServerLevel world){
        Villager villager=new Villager(EntityTypes.VILLAGER,world);
        try{
            var tag=new CompoundTag();LostEngineer.prepareSummon(tag);villager.load(TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),tag));
            villager.setVillagerData(villager.getVillagerData().withLevel(3).withProfession(world.registryAccess(),VillagerProfession.TOOLSMITH));
            LostEngineer.addLevel(villager,world);
            var offer=villager.getOffers().stream().filter(o->o.getResult().is(Items.SAND)
                    && o.getResult().getCount()==16 && o.getItemCostA().item().value()==Items.COOKED_COD
                    && o.getItemCostA().count()==6).findFirst().orElseThrow();
            require(offer.getXp()==10,"cooked-cod-to-sand offer awards its declared ten villager XP");
            var negativeDemand=StoryOfferFactory.govnoshevanie2$offer(offer.getItemCostA(),offer.getItemCostB(),offer.getResult(),
                    2,12,true,-3,-9,.25f,10);
            require(negativeDemand.getDemand()==-9 && negativeDemand.getSpecialPriceDiff()==-3 && negativeDemand.getXp()==10,
                    "native offer constructor keeps special price, demand and XP in distinct fields");
            villager.getOffers().set(villager.getOffers().indexOf(offer),negativeDemand);LostEngineer.reconcileOffers(villager,world);
            offer=villager.getOffers().stream().filter(o->o.getResult().is(Items.SAND)).findFirst().orElseThrow();
            require(offer.getDemand()==-9 && offer.getXp()==10 && offer.getUses()==2,
                    "saved negative demand never becomes negative XP when engineer trades are rebuilt");
            villager.setVillagerXp(VillagerData.getMaxXpPerLevel(3)-offer.getXp());
            int before=villager.getVillagerXp();villager.notifyTrade(offer);int after=villager.getVillagerXp();
            require(before==140 && after==150 && villager.getVillagerData().level()==4,
                    "native cooked-cod trade increases cumulative XP through level-3 promotion despite a reset progress bar");
            checks.add("cooked cod 6 for sand 16 adds ten cumulative villager XP; level-up resets only the relative bar");
        }finally{villager.discard();}
    }
    private void checkEngineerFoodBookPrices(ServerLevel world){
        Villager villager=new Villager(EntityTypes.VILLAGER,world);
        try{
            var tag=new CompoundTag();LostEngineer.prepareSummon(tag);villager.load(TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),tag));
            for(int tier=1;tier<=3;tier++){
                villager.setVillagerData(villager.getVillagerData().withLevel(tier).withProfession(world.registryAccess(),VillagerProfession.TOOLSMITH));
                LostEngineer.addLevel(villager,world);
            }
            var prepared=Set.of(Items.COOKED_BEEF,Items.COOKED_PORKCHOP,Items.COOKED_MUTTON,Items.COOKED_CHICKEN,
                    Items.COOKED_RABBIT,Items.COOKED_COD,Items.COOKED_SALMON,Items.BAKED_POTATO,Items.BREAD,
                    Items.COOKIE,Items.PUMPKIN_PIE,Items.CAKE,Items.DRIED_KELP,Items.MUSHROOM_STEW,
                    Items.RABBIT_STEW,Items.BEETROOT_SOUP);
            var randomBooks=List.of("tracking_bug","surveillance_camera","life_factor_masker","advanced_helmet","armor_configurator");
            require(recipeOffer(villager,"advanced_helmet").getResult().get(DataComponents.RECIPES).stream()
                    .map(key->key.identifier().getPath()).collect(java.util.stream.Collectors.toSet())
                    .equals(Set.of("advanced_helmet","advanced_chestplate","advanced_leggings","advanced_boots")),
                    "single level-three book unlocks all four advanced armor recipes");
            for(String recipe:randomBooks){
                var offer=recipeOffer(villager,recipe);
                require(prepared.contains(offer.getItemCostA().item().value())
                                && offer.getItemCostA().count()>=1 && offer.getItemCostA().count()<=2,
                        "recipe book "+recipe+" has a prepared-food price of one or two");
                offer.increaseUses();
                var item=offer.getItemCostA().item().value();int count=offer.getItemCostA().count();
                LostEngineer.reconcileOffers(villager,world);
                var first=recipeOffer(villager,recipe);
                LostEngineer.reconcileOffers(villager,world);
                var second=recipeOffer(villager,recipe);
                require(first.getItemCostA().item().value()==item && first.getItemCostA().count()==count
                                && second.getItemCostA().item().value()==item && second.getItemCostA().count()==count
                                && first.getUses()==1 && second.getUses()==1,
                        "recipe book "+recipe+" retains its prepared-food price and uses through repeated reconciliation");
            }
            var legacy=recipeOffer(villager,"tracking_bug");
            villager.getOffers().set(villager.getOffers().indexOf(legacy),StoryOfferFactory.govnoshevanie2$offer(
                    new net.minecraft.world.item.trading.ItemCost(Items.RABBIT_STEW,64),legacy.getItemCostB(),
                    legacy.getResult().copy(),legacy.getUses(),legacy.getMaxUses(),legacy.shouldRewardExp(),
                    legacy.getSpecialPriceDiff(),legacy.getDemand(),legacy.getPriceMultiplier(),legacy.getXp()));
            LostEngineer.reconcileOffers(villager,world);
            var migrated=recipeOffer(villager,"tracking_bug");var migratedItem=migrated.getItemCostA().item().value();int migratedCount=migrated.getItemCostA().count();
            require(migrated.getUses()==1 && prepared.contains(migratedItem) && migratedCount>=1 && migratedCount<=2
                            && !(migratedItem==Items.RABBIT_STEW && migratedCount==64),
                    "legacy rabbit-stew stack price migrates once to a valid prepared-food price");
            LostEngineer.reconcileOffers(villager,world);var migratedAgain=recipeOffer(villager,"tracking_bug");
            require(migratedAgain.getItemCostA().item().value()==migratedItem && migratedAgain.getItemCostA().count()==migratedCount
                            && migratedAgain.getUses()==1,"migrated food price and uses persist on later reconciliation");

            requireTrade(villager,"silicon_smelter",Items.RABBIT_STEW,8);
            requireTrade(villager,"microprocessor_factory",Items.BEETROOT_SOUP,16);
            var cod=villager.getOffers().stream().filter(offer->offer.getResult().is(Items.SAND)
                    && offer.getResult().getCount()==16 && offer.getItemCostA().item().value()==Items.COOKED_COD).findFirst().orElseThrow();
            require(cod.getItemCostA().item().value()==Items.COOKED_COD && cod.getItemCostA().count()==6
                            && cod.getResult().is(Items.SAND) && cod.getResult().getCount()==16,
                    "explicit cooked-cod and sand trade price remains six for sixteen");
            checks.add("food-priced recipe books persist one-time randomized prices and legacy migration; explicit trades retain declared costs");
        }finally{villager.discard();}
    }
    private static net.minecraft.world.item.trading.MerchantOffer recipeOffer(Villager villager,String recipe){
        return villager.getOffers().stream().filter(offer->{
            var recipes=offer.getResult().get(DataComponents.RECIPES);
            return offer.getResult().is(Items.KNOWLEDGE_BOOK) && recipes!=null
                    && recipes.stream().anyMatch(key->key.identifier().getPath().equals(recipe));
        }).findFirst().orElseThrow(()->new AssertionError("missing engineer recipe offer "+recipe));
    }
    private static void requireTrade(Villager villager,String recipe,Item input,int count){
        var offer=recipeOffer(villager,recipe);
        require(offer.getItemCostA().item().value()==input && offer.getItemCostA().count()==count,
                "explicit recipe trade "+recipe+" keeps its declared input cost");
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
