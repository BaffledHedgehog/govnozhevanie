package dev.govnoshevanie2;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Sends native clicks, including the three drag phases, then uses stacked potions. */
public final class InventorySyncClientProbe implements ClientModInitializer {
    private int ticks,age,phase,wait;private final Map<String,Boolean> checks=new LinkedHashMap<>();
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(c->{
        if(c.player==null||c.level==null){if(++ticks>1800)finish(c,false,"join timeout");return;}if(++age<140)return;if(age>1600){finish(c,false,"phase timeout "+phase);return;}if(wait-->0)return;
        try{var menu=c.player.containerMenu;
            switch(phase){
                case 0 -> {if(c.gui.screen() instanceof AbstractContainerScreen<?>)next();else {c.gameMode.useItemOn(c.player,InteractionHand.MAIN_HAND,new BlockHitResult(new Vec3(8.5,180.5,8.5),Direction.UP,new BlockPos(8,180,8),false));wait=20;}}
                case 1 -> {check("potion_wire_limit_64",menu.getSlot(0).getItem().getMaxStackSize()==64);click(c,0,0,ContainerInput.PICKUP);next();}
                case 2 -> {check("cursor_64",menu.getCarried().getCount()==64&&menu.getCarried().getMaxStackSize()==64);click(c,14,0,ContainerInput.PICKUP);next();}
                case 3 -> {click(c,14,1,ContainerInput.PICKUP);next();}
                case 4 -> {check("split_32",menu.getCarried().getCount()==32&&menu.getSlot(14).getItem().getCount()==32);click(c,15,0,ContainerInput.PICKUP);next();}
                case 5 -> {click(c,14,0,ContainerInput.PICKUP);next();}
                case 6 -> {click(c,-999,0,ContainerInput.QUICK_CRAFT);click(c,16,1,ContainerInput.QUICK_CRAFT);click(c,17,1,ContainerInput.QUICK_CRAFT);click(c,-999,2,ContainerInput.QUICK_CRAFT);next();}
                case 7 -> {check("drag_split_no_reset",menu.getCarried().isEmpty()&&menu.getSlot(16).getItem().getCount()==16&&menu.getSlot(17).getItem().getCount()==16);click(c,4,0,ContainerInput.PICKUP);next();}
                case 8 -> {click(c,5,0,ContainerInput.PICKUP);next();}
                case 9 -> {check("books_merge_64",menu.getCarried().isEmpty()&&menu.getSlot(5).getItem().getCount()==64);click(c,6,0,ContainerInput.PICKUP);next();}
                case 10 -> {click(c,5,0,ContainerInput.PICKUP);next();}
                case 11 -> {check("different_books_swap",menu.getCarried().getCount()==64&&menu.getSlot(5).getItem().getCount()==32);click(c,4,0,ContainerInput.PICKUP);next();}
                case 12 -> {click(c,7,0,ContainerInput.PICKUP);next();}
                case 13 -> {click(c,8,0,ContainerInput.PICKUP);next();}
                case 14 -> {check("same_maps_merge_64",menu.getCarried().isEmpty()&&menu.getSlot(8).getItem().getCount()==64);click(c,9,0,ContainerInput.PICKUP);next();}
                case 15 -> {click(c,8,0,ContainerInput.PICKUP);next();}
                case 16 -> {check("different_map_ids_swap",menu.getCarried().getCount()==64&&menu.getSlot(8).getItem().getCount()==32);click(c,7,0,ContainerInput.PICKUP);next();}
                case 17 -> {click(c,10,0,ContainerInput.PICKUP);next();}
                case 18 -> {click(c,11,0,ContainerInput.PICKUP);next();}
                case 19 -> {check("custom_journals_merge_64",menu.getCarried().isEmpty()&&menu.getSlot(11).getItem().getCount()==64);snapshot("clicks");click(c,15,0,ContainerInput.SWAP);next();}
                case 20 -> {click(c,2,1,ContainerInput.SWAP);next();}
                case 21 -> {click(c,3,2,ContainerInput.SWAP);next();}
                case 22 -> {c.player.closeContainer();c.player.getInventory().setSelectedSlot(0);next();}
                case 23 -> {c.options.keyUse.setDown(true);c.gameMode.useItem(c.player,InteractionHand.MAIN_HAND);wait=38;phase++;}
                case 24 -> {c.options.keyUse.setDown(false);check("drink_decrements_stack",c.player.getInventory().getItem(0).getCount()==31);snapshot("drink");c.player.getInventory().setSelectedSlot(1);next();}
                case 25 -> {c.player.setXRot(60);c.gameMode.useItem(c.player,InteractionHand.MAIN_HAND);next();}
                case 26 -> {check("splash_decrements_stack",c.player.getInventory().getItem(1).getCount()==63);c.player.getInventory().setSelectedSlot(2);next();}
                case 27 -> {c.gameMode.useItem(c.player,InteractionHand.MAIN_HAND);next();}
                case 28 -> {check("lingering_decrements_stack",c.player.getInventory().getItem(2).getCount()==63);snapshot("throw");next();}
                case 29 -> {c.gameMode.useItemOn(c.player,InteractionHand.MAIN_HAND,new BlockHitResult(new Vec3(8.5,180.5,8.5),Direction.UP,new BlockPos(8,180,8),false));next();}
                case 30 -> {if(!(c.gui.screen() instanceof AbstractContainerScreen<?>)){phase=29;break;}check("reopened_stacks_intact",menu.getSlot(11).getItem().getCount()==64&&menu.getSlot(16).getItem().getCount()==16);finish(c,checks.values().stream().allMatch(Boolean::booleanValue),"completed");}
            }
        }catch(Throwable e){finish(c,false,e.toString());}
    });}
    private void check(String k,boolean pass){checks.put(k,pass);if(!pass)throw new IllegalStateException(k);}
    private void next(){phase++;wait=12;}
    private static void click(Minecraft c,int slot,int button,ContainerInput type){c.gameMode.handleContainerInput(c.player.containerMenu.containerId,slot,button,type,c.player);}
    private static void snapshot(String phase)throws Exception{Files.writeString(Path.of("E:/servers_mew/govnozhevanie/.tools/followup-check/inventory-request.txt"),phase);}
    private void finish(Minecraft c,boolean ok,String why){c.options.keyUse.setDown(false);try{Files.writeString(c.gameDirectory.toPath().resolve("inventory-client.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",ok?"PASS":"FAIL","reason",why,"phase",phase,"checks",checks)));}catch(Exception e){e.printStackTrace();}c.stop();}
}
