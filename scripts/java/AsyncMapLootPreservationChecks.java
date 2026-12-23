package dev.govnoshevanie2.async;

import dev.govnoshevanie2.*;
import dev.govnoshevanie2.async.core.PendingMaps;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.item.trading.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.saveddata.maps.*;
import net.minecraft.world.level.storage.TagValueInput;
import static dev.govnoshevanie2.NexusAbility.*;

/** Actual async completion mutates an already-delivered native chest stack. */
public final class AsyncMapLootPreservationChecks {
    private AsyncMapLootPreservationChecks(){}
    public static void run(ServerLevel level,List<String> checks){
        var decoration=BuiltInRegistries.MAP_DECORATION_TYPE.listElements().findFirst().orElseThrow();
        for(boolean relic:List.of(false,true)){
            var map=Items.FILLED_MAP.getDefaultInstance();
            map.set(DataComponents.MAP_ID,level.getFreeMapId());
            map.set(DataComponents.CUSTOM_NAME,Component.literal(relic?"Generated Nexus map":"Already delivered map"));
            var originalLore=new ItemLore(List.of(Component.literal("Original loot lore")));
            map.set(DataComponents.LORE,originalLore);
            var custom=new CompoundTag();custom.putString("preserve_loot","not pending metadata");
            map.set(DataComponents.CUSTOM_DATA,CustomData.of(custom));
            if(relic){
                map.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",Conditions.ALWAYS,List.of(new Effect(
                        new PositionSpec(NexusAbility.Position.SELF_FEET,0,0,0,0),new TargetSpec(Target.SELF,Filter.LIVING),
                        new ActionSpec(Kind.HEAL,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new Parameters(8.202,20,1,1)))),20));
                EnchantmentHelper.updateEnchantments(map,mutable->mutable.set(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING),3));
                NexusArtifacts.applyArtifact(map,new NexusArtifacts.Stats(1,0,0,3,7));
            }
            var expected=map.copy();
            String id=pending(map,level,(byte)2);
            if(!relic)map.set(DataComponents.LORE,new ItemLore(List.of(Content.description("govnoshevanie2.async_structure.map_pending"))));
            var copy=map.copy();
            var chest=new ChestBlockEntity(new BlockPos(1,100,1),Blocks.CHEST.defaultBlockState());
            chest.setItem(7,map);
            require(chest.getItem(7)==map,"native chest must retain actual async result stack reference");
            MapLogic.finish(level,map,id,map.get(DataComponents.MAP_ID),null,decoration,originalLore,null);
            require(chest.getItem(7)==map&&!map.isEmpty()&&map.getCount()==expected.getCount(),"no-result callback must not delete already-delivered "+(relic?"relic":"plain")+" map");
            same(expected,map,"no-result completion preserves every loot component");
            require(MapLogic.pendingId(map)==null,"completed map must not keep pending marker");
            var data=level.getMapData(map.get(DataComponents.MAP_ID));
            require(data!=null&&data.dimension.equals(level.dimension())&&data.scale==2,"failed map must retain usable native map data in original dimension");
            require(Math.abs(data.centerX-120)<=256&&Math.abs(data.centerZ+220)<=256,"fallback native map stays near original search origin");
            require(!MapLogic.resolve(copy,level,null)&&MapLogic.pendingId(copy)==null,"copy of pending map must resolve from same finished result");
            same(expected,copy,"pending map copy preserves count and all loot metadata");
            for(int i=0;i<3;i++)require(!MapLogic.resolve(map,level,null)&&ItemStack.matches(expected,map),"repeated chest/map refresh must not delete or duplicate finished map");
            var restored=new ChestBlockEntity(chest.getBlockPos(),chest.getBlockState());
            restored.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),chest.saveWithoutMetadata(level.registryAccess())));
            same(expected,restored.getItem(7),"finished chest map survives native block-entity NBT roundtrip");
            require(restored.getItem(6).isEmpty()&&restored.getItem(8).isEmpty(),"fallback creates no duplicate chest item");
            checks.add("async maps: actual no-result callback preserves delivered "+(relic?"Nexus ability/enchantment/quality":"ordinary")+" loot, pending copies, native map data and chest NBT");
        }
        var map=Items.FILLED_MAP.getDefaultInstance();map.set(DataComponents.MAP_ID,level.getFreeMapId());
        String id=pending(map,level,(byte)1);var found=new BlockPos(310,70,-510);
        var saved=MapItemSavedData.createFresh(found.getX(),found.getZ(),(byte)1,true,true,level.dimension());
        MapLogic.finish(level,map,id,map.get(DataComponents.MAP_ID),new MapLogic.Found(found,saved),decoration,ItemLore.EMPTY,null);
        require(level.getMapData(map.get(DataComponents.MAP_ID))==saved&&map.get(DataComponents.MAP_DECORATIONS).decorations().containsKey("+"),"successful callback still installs exact native map data and target marker");
        for(boolean remove:List.of(false,true))merchant(level,decoration,remove);
        checks.add("async maps: successful target marker and both merchant failure policies remain unchanged");
    }
    public static void targets(ServerLevel level,List<String> checks){
        var inherited=level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(StructureTags.ON_TREASURE_MAPS).orElseThrow();
        var actual=NexusExplorationMaps.destination(level,inherited);
        if(NexusWorlds.profile(level)==null){require(actual==inherited,"ordinary dimension exploration targets unchanged");return;}
        var expected=new LinkedHashSet<Holder<net.minecraft.world.level.levelgen.structure.Structure>>();
        var biomes=level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
        for(var set:level.getChunkSource().getGeneratorState().possibleStructureSets())for(var entry:set.value().structures())
            if(entry.structure().value().biomes().stream().anyMatch(b->biomes.stream().anyMatch(candidate->candidate.unwrapKey().equals(b.unwrapKey()))))expected.add(entry.structure());
        require(!expected.isEmpty()&&new LinkedHashSet<>(actual.stream().toList()).equals(expected),"Nexus map targets must cover exactly current generator structures with possible biomes");
        require(actual.stream().anyMatch(h->h.unwrapKey().orElseThrow().identifier().equals(NexusWorlds.profile(level).key("stronghold"))),"Nexus exploration map target pool must include own stronghold");
        require(actual.stream().noneMatch(h->h.unwrapKey().orElseThrow().identifier().getPath().startsWith("nexus/")&&!h.unwrapKey().orElseThrow().identifier().getPath().startsWith(NexusWorlds.profile(level).key("").getPath())),"Nexus map target pool must exclude foreign world's structures");
        checks.add("Nexus exploration maps: inherited treasure/biome-specific targets replaced by all "+actual.size()+" actual current-dimension structures, including own stronghold");
    }
    private static String pending(ItemStack map,ServerLevel level,byte zoom){
        String id=PendingMaps.newId();var pending=new CompoundTag();pending.putString("id",id);
        pending.putInt("x",120);pending.putInt("y",70);pending.putInt("z",-220);pending.putByte("zoom",zoom);
        pending.putString("dimension",level.dimension().identifier().toString());
        CustomData.update(DataComponents.CUSTOM_DATA,map,t->t.put(PendingMaps.TAG,pending));return id;
    }
    private static void merchant(ServerLevel level,Holder<MapDecorationType> decoration,boolean remove){
        var merchant=EntityTypes.VILLAGER.create(level,EntitySpawnReason.COMMAND);require(merchant!=null,"merchant fixture");
        boolean old=AsyncStructureSearch.config().removeTradeWhenNothingFound;
        try{
            AsyncStructureSearch.config().removeTradeWhenNothingFound=remove;
            var map=Items.FILLED_MAP.getDefaultInstance();map.set(DataComponents.MAP_ID,level.getFreeMapId());
            var offer=new MerchantOffer(new ItemCost(Items.EMERALD),map,3,1,.05F);merchant.getOffers().clear();merchant.getOffers().add(offer);
            var result=offer.getResult();String id=pending(result,level,(byte)2);
            MapLogic.finish(level,result,id,result.get(DataComponents.MAP_ID),null,decoration,ItemLore.EMPTY,merchant);
            require(!result.isEmpty()&&MapLogic.pendingId(result)==null,"failed merchant result remains serializable map");
            require(remove?merchant.getOffers().isEmpty():merchant.getOffers().size()==1&&offer.isOutOfStock(),"merchant failure policy must remain "+(remove?"remove":"sold-out"));
        }finally{AsyncStructureSearch.config().removeTradeWhenNothingFound=old;merchant.discard();}
    }
    private static void same(ItemStack expected,ItemStack actual,String message){
        var expectedData=expected.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        var actualData=actual.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();actualData.remove(PendingMaps.TAG);
        require(expected.getItem()==actual.getItem()&&expected.getCount()==actual.getCount()&&expectedData.equals(actualData),message+" (identity/count/custom data)");
        var keys=new LinkedHashSet<>(expected.getComponents().keySet());keys.addAll(actual.getComponents().keySet());
        for(var key:keys)if(key!=DataComponents.CUSTOM_DATA)require(Objects.equals(expected.get(key),actual.get(key)),message+" component="+key);
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
