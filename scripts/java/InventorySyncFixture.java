package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.item.alchemy.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.saveddata.maps.MapId;
import java.nio.file.*;
import java.util.*;

/** Agent-only fixture: checks server totals after actual client inventory/use packets. */
public final class InventorySyncFixture implements ModInitializer {
    private ServerPlayer player; private ChestBlockEntity chest; private int ticks;
    private final Map<String,Object> checks=new LinkedHashMap<>(); private String last="";
    @Override public void onInitialize(){
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{
            if(!handler.player.getGameProfile().name().equals("GV2InventoryTest"))return;
            player=handler.player;player.closeContainer();player.getInventory().clearContent();player.setGameMode(GameType.SURVIVAL);
            var level=server.overworld();for(int x=5;x<=12;x++)for(int z=5;z<=14;z++)level.setBlock(new BlockPos(x,179,z),Blocks.STONE.defaultBlockState(),3);
            var pos=new BlockPos(8,180,8);level.setBlock(pos,Blocks.CHEST.defaultBlockState(),3);chest=(ChestBlockEntity)level.getBlockEntity(pos);chest.clearContent();
            chest.setItem(0,potion(Items.POTION,64,Potions.WATER));chest.setItem(1,potion(Items.POTION,32,Potions.HEALING));
            chest.setItem(2,potion(Items.SPLASH_POTION,64,Potions.WATER));chest.setItem(3,potion(Items.LINGERING_POTION,64,Potions.WATER));
            chest.setItem(4,book(32,"same"));chest.setItem(5,book(32,"same"));chest.setItem(6,book(32,"other"));
            var map=MapItem.create(level,0,0,(byte)0,false,false);map.setCount(32);chest.setItem(7,map);chest.setItem(8,map.copy());
            var other=MapItem.create(level,0,0,(byte)0,false,false);other.setCount(32);chest.setItem(9,other);
            chest.setItem(10,new ItemStack(Content.ENGINEER_NOTES,32));chest.setItem(11,new ItemStack(Content.ENGINEER_NOTES,32));
            player.teleportTo(level,8.5,180,11.5,Set.of(),180,24,true);player.inventoryMenu.broadcastFullState();
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{if(player==null||++ticks%5!=0)return;try{
            var request=Path.of("../.tools/followup-check/inventory-request.txt");if(!Files.exists(request))return;String phase=Files.readString(request).trim();if(phase.equals(last))return;last=phase;
            var totals=new TreeMap<String,Integer>();for(int i=0;i<27;i++)add(totals,chest.getItem(i));for(var slot:player.inventoryMenu.slots)if(slot.container==player.getInventory())add(totals,slot.getItem());add(totals,player.containerMenu.getCarried());
            var expected=new TreeMap<String,Integer>(Map.of("water_potion",phase.equals("drink")||phase.equals("throw")?63:64,"healing_potion",32,"splash_potion",phase.equals("throw")?63:64,"lingering_potion",phase.equals("throw")?63:64,"written_book",96,"filled_map",96,"engineer_notes",64));
            if(phase.equals("drink")||phase.equals("throw"))expected.put("glass_bottle",1);
            boolean ok=totals.equals(expected);checks.put(phase,Map.of("passed",ok,"totals",totals,"expected",expected));
            Files.writeString(Path.of("../.tools/followup-check/inventory-server.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(checks));
            System.out.println("GV2_INVENTORY "+phase+" "+ok+" "+totals);
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    private static ItemStack potion(Item item,int n,net.minecraft.core.Holder<Potion> p){var s=new ItemStack(item,n);s.set(DataComponents.POTION_CONTENTS,new PotionContents(p));return s;}
    private static ItemStack book(int n,String text){var s=new ItemStack(Items.WRITTEN_BOOK,n);s.set(DataComponents.WRITTEN_BOOK_CONTENT,new WrittenBookContent(net.minecraft.server.network.Filterable.passThrough(text),"GV2",0,List.of(net.minecraft.server.network.Filterable.passThrough(Component.literal(text))),true));return s;}
    private static void add(Map<String,Integer> out,ItemStack s){if(s.isEmpty())return;String key=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();if(s.is(Items.POTION))key=s.getOrDefault(DataComponents.POTION_CONTENTS,PotionContents.EMPTY).potion().orElseThrow().is(Potions.WATER)?"water_potion":"healing_potion";out.merge(key,s.getCount(),Integer::sum);}
}
